# CIVICFIX STAGE 2.7 — AI SERVICE & BACKEND INTEGRATION REPORT

**Date:** 2026-12-08  
**Workspace:** `C:\Users\harsh\Downloads\stitch_civicfix_ai_platform_design`

## 1. Python FastAPI Microservice (`ai-service/`)
- **Structure:**
  - `ai-service/app/main.py` (`GET /health`, `GET /ready`, `GET /model-info`, `POST /analyze`)
  - `ai-service/app/config.py`, `schemas.py`, `model_loader.py`, `inference.py`, `image_processing.py`, `measurement.py`, `severity.py`, `recommendations.py`
  - `ai-service/models/waste_pothole_manhole_yolo11n.pt` (`5.51 MB`, MIT)
  - `ai-service/requirements.txt`, `Dockerfile`, `README.md`, `tests/test_ai_service.py`
- **Operational Controls:**
  - Singleton model loading with `YOLO_AUTOINSTALL=false` and `ULTRALYTICS_OFFLINE=true`.
  - Concurrency semaphore (`MAX_CONCURRENT_INFERENCE=4`), timeout (`15.0s`), optional `X-AI-Service-Secret` header validation, `10 MB` upload cap, EXIF stripping, and guaranteed `tempfile` cleanup.

## 2. Spring Boot Integration (`backend/`)
- **`VisionTriageProperties.java`:** Added `localServiceUrl` (`civicfix.ai.vision.local-service-url`) and `localServiceSecret`.
- **`PotholeDetectionService.java`:** Added `callLocalAiService(imageBytes, imgWidth, imgHeight)` posting multipart `evidence.jpg` to `{localServiceUrl}/analyze`, normalizing bounding boxes (`double`) and `confidence` (`BigDecimal`) into `PotholeBox` / `PotholeDetection`, with clean fallback to Gemini (if configured) or `UNAVAILABLE` without blocking complaint creation.
- Existing Officer AI adjudication/override and Field Worker recommendation/evidence workflows remain intact.
