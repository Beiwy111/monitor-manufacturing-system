import base64
import importlib.util
from pathlib import Path

import cv2
import numpy as np
import pytest
from fastapi.testclient import TestClient

ROOT = Path(__file__).resolve().parents[1]
KEY = "test-only-" + "x" * 40


def test_service_exists():
    assert importlib.util.find_spec("pad_service") is not None


@pytest.fixture(scope="module")
def service():
    import pad_service
    with TestClient(pad_service.create_app(api_key=KEY)) as client:
        yield client


def payload(width=640, height=480):
    success, encoded = cv2.imencode(".jpg", np.zeros((height, width, 3), np.uint8))
    assert success
    return {"image": base64.b64encode(encoded).decode(),
            "box": {"x": 200, "y": 100, "width": 100, "height": 160}}


def post(service, body):
    return service.post("/check", json=body, headers={"X-API-Key": KEY})


def test_health_and_real_model_smoke(service):
    health = service.get("/health", headers={"X-API-Key": KEY})
    assert health.status_code == 200
    assert health.json()["ready"] is True
    response = post(service, payload())
    assert response.status_code == 200
    result = response.json()
    assert result["modelVersion"] == health.json()["modelVersion"]
    assert len(result["modelScores"]) == 2
    assert all(0 <= score <= 1 for score in result["modelScores"])
    assert result["liveScore"] == pytest.approx(sum(result["modelScores"]) / 2)
    assert result["label"] in ("live", "spoof")
    assert "access-control-allow-origin" not in response.headers


def test_auth_fails_before_parsing_and_never_reflects_payload(service):
    response = service.post("/check", content="private-biometric-data")
    assert response.status_code == 401
    assert "private-biometric-data" not in response.text
    assert service.get("/health").status_code == 401


@pytest.mark.parametrize("key", ["a" * 31, "a" * 32 + "\t", "a" * 32 + "\n", "a" * 16 + " " + "a" * 16])
def test_invalid_secrets_rejected(key):
    from pad_service import create_app
    with pytest.raises(ValueError, match="FACE_PAD_API_KEY"):
        create_app(api_key=key)


@pytest.mark.parametrize("field,value", [("x", -1), ("width", 0), ("x", True),
                                        ("x", 1.5), ("height", 10000), ("x", "3")])
def test_invalid_boxes_fail_closed(service, field, value):
    body = payload()
    body["box"][field] = value
    assert post(service, body).status_code == 422


@pytest.mark.parametrize("image", ["not-base64", "data:image/jpeg;base64,Zm9v", "Zm9v"])
def test_non_jpeg_rejected(service, image):
    body = payload()
    body["image"] = image
    response = post(service, body)
    assert response.status_code == 422
    assert image not in response.text


def test_dimension_limit_checked_before_decode(service):
    assert post(service, payload(width=2049)).status_code == 422
    assert post(service, payload(height=239)).status_code == 422


def test_body_limit(service):
    response = service.post("/check", content=b" " * (4 * 1024 * 1024 + 1),
                            headers={"X-API-Key": KEY, "Content-Type": "application/json"})
    assert response.status_code == 413


def test_extra_browser_decision_rejected(service):
    body = payload()
    body["passed"] = True
    assert post(service, body).status_code == 422


def test_busy_is_fail_closed(service):
    lock = service.app.state.inference_slot
    assert lock.acquire(blocking=False)
    try:
        assert post(service, payload()).status_code == 503
    finally:
        lock.release()


def test_key_is_required(monkeypatch):
    from pad_service import create_app
    monkeypatch.delenv("FACE_PAD_API_KEY", raising=False)
    with pytest.raises(ValueError, match="FACE_PAD_API_KEY"):
        create_app()


def test_weight_tampering_rejected(tmp_path):
    from pad_service import verify_model_file, MODEL_SPECS
    path = tmp_path / MODEL_SPECS[0][0]
    path.write_bytes(b"not a trusted model")
    with pytest.raises(RuntimeError, match="checksum"):
        verify_model_file(path, MODEL_SPECS[0][3])


@pytest.mark.parametrize("name,coords,label,low,high", [
    ("image_F1.jpg", [178, 136, 224, 226], "spoof", 0.06, 0.08),
    ("image_F2.jpg", [120, 252, 253, 256], "spoof", 0.19, 0.22),
    ("image_T1.jpg", [106, 147, 208, 214], "live", 0.99, 1.0),
])
def test_official_upstream_camera_samples(service, name, coords, label, low, high):
    # Upstream JPEGs have EXIF=6. Normalize in memory as the browser canvas does,
    # so the annotated display-space boxes refer to the actual encoded pixels.
    frame = cv2.imread(str(ROOT / "tests" / "fixtures" / name))
    success, encoded = cv2.imencode(".jpg", frame, [cv2.IMWRITE_JPEG_QUALITY, 100])
    assert success
    body = {"image": base64.b64encode(encoded).decode(),
            "box": dict(zip(["x", "y", "width", "height"], coords))}
    response = post(service, body)
    assert response.status_code == 200
    result = response.json()
    assert result["label"] == label
    assert low < result["liveScore"] <= high
    assert all(score >= 0.9 for score in result["modelScores"]) == (label == "live")

