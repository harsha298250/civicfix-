# CivicFix AI Road Damage Inference Service

FastAPI microservice running real Ultralytics YOLO11n inference using `Ank0805/waste-pothole-manhole-detection` (MIT license).

## Supported Classes
- `pothole`
- `open_manhole`
- `waste_pile`

Unsupported classes (`longitudinal_crack`, `transverse_crack`, `alligator_crack`) are explicitly reported as unsupported by this checkpoint.

## Endpoints
- `GET /health`
- `GET /ready`
- `GET /model-info`
- `POST /analyze` (multipart `file`, optional `pixels_per_cm`, `calibration_method`)

## Local Run
```bash
uvicorn app.main:app --host 127.0.0.1 --port 8001
```
