"""Local CPU presentation-attack detection. Images exist only in request memory."""
from __future__ import annotations

import asyncio
import base64
import binascii
from contextlib import asynccontextmanager
import hashlib
import hmac
import io
import os
from pathlib import Path
import threading
import warnings

import cv2
from fastapi import FastAPI, HTTPException, Request
from fastapi.responses import JSONResponse
import numpy as np
from PIL import Image, UnidentifiedImageError
from pydantic import BaseModel, ConfigDict, Field, StrictInt, ValidationError
from starlette.concurrency import run_in_threadpool
import torch

from vendor.MiniFASNet import MiniFASNetV1SE, MiniFASNetV2
from vendor.generate_patches import CropImage

ROOT = Path(__file__).resolve().parent
MODEL_VERSION = "sfaf-b6d5f04ad787-v1"
MAX_BODY_BYTES = 4 * 1024 * 1024
MAX_IMAGE_BYTES = 3 * 1024 * 1024
MODEL_SPECS = (
    ("2.7_80x80_MiniFASNetV2.pth", MiniFASNetV2, 2.7,
     "a5eb02e1843f19b5386b953cc4c9f011c3f985d0ee2bb9819eea9a142099bec0"),
    ("4_0_0_80x80_MiniFASNetV1SE.pth", MiniFASNetV1SE, 4.0,
     "84ee1d37d96894d5e82de5a57df044ef80a58be2b218b5ed7cdfd875ec2f5990"),
)


class Box(BaseModel):
    model_config = ConfigDict(extra="forbid")
    x: StrictInt = Field(ge=0, le=2048)
    y: StrictInt = Field(ge=0, le=2048)
    width: StrictInt = Field(ge=1, le=2048)
    height: StrictInt = Field(ge=1, le=2048)


class CheckInput(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    image: str = Field(min_length=4, max_length=MAX_BODY_BYTES)
    box: Box


def verify_model_file(path: Path, expected_sha256: str) -> None:
    if hashlib.sha256(path.read_bytes()).hexdigest() != expected_sha256:
        raise RuntimeError("PAD model checksum mismatch")


def decode_image(encoded: str, box: Box) -> np.ndarray:
    try:
        raw = base64.b64decode(encoded, validate=True)
    except (binascii.Error, ValueError):
        raise HTTPException(422, "Invalid JPEG image") from None
    if len(raw) > MAX_IMAGE_BYTES:
        raise HTTPException(413, "Image too large")
    # Inspect the JPEG dimensions before allocating its decoded pixel buffer.
    try:
        with warnings.catch_warnings():
            warnings.simplefilter("error", Image.DecompressionBombWarning)
            with Image.open(io.BytesIO(raw)) as header:
                width, height = header.size
                if header.format != "JPEG" or not (240 <= width <= 2048 and 240 <= height <= 2048):
                    raise ValueError("Unsupported JPEG dimensions")
                if width * height > 4_000_000:
                    raise ValueError("Too many pixels")
    except (UnidentifiedImageError, OSError, ValueError, Image.DecompressionBombError,
            Image.DecompressionBombWarning):
        raise HTTPException(422, "Invalid JPEG image or dimensions") from None
    if box.x + box.width > width or box.y + box.height > height:
        raise HTTPException(422, "Face box outside image")
    try:
        # Ignore EXIF orientation: box coordinates refer to the actual encoded pixels.
        image = cv2.imdecode(np.frombuffer(raw, dtype=np.uint8),
                             cv2.IMREAD_COLOR | cv2.IMREAD_IGNORE_ORIENTATION)
    except cv2.error:
        raise HTTPException(422, "Invalid JPEG image") from None
    if image is None or image.shape != (height, width, 3):
        raise HTTPException(422, "Invalid JPEG image")
    return image


class PadEngine:
    def __init__(self):
        torch.set_num_threads(2)
        self.models = []
        self.cropper = CropImage()
        for filename, constructor, scale, checksum in MODEL_SPECS:
            path = ROOT / "models" / filename
            verify_model_file(path, checksum)
            # Explicit restricted deserialization: never execute arbitrary model pickle code.
            state = torch.load(path, map_location="cpu", weights_only=True)
            state = {key.removeprefix("module."): value for key, value in state.items()}
            model = constructor(conv6_kernel=(5, 5))
            model.load_state_dict(state, strict=True)
            model.eval()
            self.models.append((model, scale))
        # Readiness includes a real forward pass through both loaded models.
        self.predict(np.zeros((480, 640, 3), dtype=np.uint8), Box(x=200, y=100, width=100, height=160))

    def predict(self, image: np.ndarray, box: Box) -> dict:
        probabilities = []
        bbox = [box.x, box.y, box.width, box.height]
        with torch.inference_mode():
            for model, scale in self.models:
                patch = self.cropper.crop(image, bbox, scale, 80, 80)
                # Upstream functional.to_tensor uses BGR CHW float in [0,255], NOT /255.
                tensor = torch.from_numpy(patch.transpose(2, 0, 1).copy()).float().unsqueeze(0)
                result = torch.softmax(model(tensor), dim=1)[0].cpu().numpy()
                if result.shape != (3,) or not np.isfinite(result).all():
                    raise RuntimeError("Invalid PAD model output")
                probabilities.append(result)
        scores = [float(result[1]) for result in probabilities]
        # Original model class 1 is live; classes 0 and 2 are spoof categories.
        label = "live" if int(np.argmax(np.mean(probabilities, axis=0))) == 1 else "spoof"
        return {"modelVersion": MODEL_VERSION, "liveScore": sum(scores) / len(scores),
                "modelScores": scores, "label": label}

    def check(self, data: CheckInput) -> dict:
        return self.predict(decode_image(data.image, data.box), data.box)


def create_app(api_key: str | None = None) -> FastAPI:
    key = api_key if api_key is not None else os.environ.get("FACE_PAD_API_KEY", "")
    if len(key) < 32 or not all(33 <= ord(char) <= 126 for char in key):
        raise ValueError("FACE_PAD_API_KEY must contain at least 32 printable ASCII characters without spaces")

    @asynccontextmanager
    async def lifespan(app: FastAPI):
        app.state.engine = PadEngine()
        app.state.ready = True
        try:
            yield
        finally:
            app.state.ready = False
            app.state.engine = None

    app = FastAPI(lifespan=lifespan, docs_url=None, redoc_url=None, openapi_url=None)
    app.state.ready = False
    app.state.inference_slot = threading.BoundedSemaphore(1)

    def authenticate(request: Request):
        supplied = request.headers.get("X-API-Key", "")
        if not hmac.compare_digest(supplied.encode("utf-8"), key.encode("ascii")):
            raise HTTPException(401, "Unauthorized")

    @app.get("/health")
    async def health(request: Request):
        authenticate(request)
        return JSONResponse({"ready": app.state.ready, "modelVersion": MODEL_VERSION},
                            status_code=200 if app.state.ready else 503)

    @app.post("/check")
    async def check(request: Request):
        authenticate(request)
        if not app.state.ready:
            raise HTTPException(503, "PAD unavailable")
        if request.headers.get("content-type", "").split(";")[0].strip() != "application/json":
            raise HTTPException(415, "JSON required")
        if not app.state.inference_slot.acquire(blocking=False):
            raise HTTPException(503, "PAD busy")
        try:
            length = request.headers.get("content-length")
            if length is not None:
                try:
                    if int(length) < 0:
                        raise ValueError()
                    if int(length) > MAX_BODY_BYTES:
                        raise HTTPException(413, "Request too large")
                except ValueError:
                    raise HTTPException(400, "Invalid content length") from None
            body = bytearray()
            try:
                async with asyncio.timeout(5):
                    async for chunk in request.stream():
                        if len(body) + len(chunk) > MAX_BODY_BYTES:
                            raise HTTPException(413, "Request too large")
                        body.extend(chunk)
            except TimeoutError:
                raise HTTPException(408, "Request timeout") from None
            try:
                data = CheckInput.model_validate_json(body)
            except ValidationError:
                # Never include pydantic errors: they may echo the biometric input.
                raise HTTPException(422, "Invalid image or face box") from None
            return await run_in_threadpool(app.state.engine.check, data)
        except HTTPException:
            raise
        except Exception:
            # Neither payloads nor traceback locals are logged or reflected.
            raise HTTPException(503, "PAD inference unavailable") from None
        finally:
            app.state.inference_slot.release()

    return app
