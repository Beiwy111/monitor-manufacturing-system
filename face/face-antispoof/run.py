"""Launch the PAD HTTP service on loopback; optional key file is never printed."""
import os
from pathlib import Path

import uvicorn


def main():
    key_file = os.environ.get("FACE_PAD_API_KEY_FILE")
    if key_file:
        os.environ["FACE_PAD_API_KEY"] = Path(key_file).read_text(encoding="utf-8-sig").strip()
    from pad_service import create_app
    uvicorn.run(create_app(), host="127.0.0.1", port=8011, workers=1,
                access_log=False, log_level="warning", server_header=False,
                timeout_keep_alive=5, limit_concurrency=8)


if __name__ == "__main__":
    main()
