# CivicFix Stage 2.7 — Pre-Deployment Audit Report

**Date:** 2026-12-08  
**Branch:** `main`  
**Remote:** `origin` (`https://github.com/harsha298250/civicfix-.git`)  
**Current HEAD:** `194fd8b` (`fix: repair citizen dashboard runtime crash and verify stage 2.6`)  

---

## 1. Inspected Files & Configuration

- **Git state:** `main` branch tracking `origin`, `16` modified files, `ai-service/`, `tests/stage27PublicMapAndPrivacy.test.js`, Stage 2.7 reports, plus unrelated `D` deletions of historical audit markdowns (which **must not** be staged or committed).
- **Model weights:** `ai-service/models/waste_pothole_manhole_yolo11n.pt` (`5,513,050` bytes / ~5.26 MB) — present locally and well within GitHub's 100 MB limit.
- **Secret scan:** `Select-String` across `src/`, `backend/src/`, and `ai-service/` found **0** leaked API keys, private keys, tokens, or `.env` files. `.gitignore` excludes `.env`, `.env.*`, `*.pem`, `*.key`, `*firebase-adminsdk*.json`, `*service-account*.json`, `dist/`, `backend/target/`, and `uploads/`.
- **Render configuration (`render.yaml` & `application-prod.yml`):**
  - Production Frontend Static Site: `civicfix-frontend` -> `https://civicfix-frontend-qkgw.onrender.com` (`VITE_API_BASE_URL=https://civicfix-backend-wx6m.onrender.com/api`, `VITE_DEMO_MODE=false`)
  - Production Backend Web Service: `civicfix-backend` -> `https://civicfix-backend-wx6m.onrender.com` (Java 21, Spring Boot 3.3.4, CORS `https://civicfix-frontend-qkgw.onrender.com`)
- **AI Microservice (`ai-service/Dockerfile`, `ai-service/requirements.txt`, `ai-service/app/config.py`):**
  - Supported classes: `waste_pile`, `pothole`, `open_manhole` (`Ank0805/waste-pothole-manhole-detection`, YOLO11n, MIT license). Does **not** support road-crack subclasses (`longitudinal_crack`, `transverse_crack`, `alligator_crack`).
  - **Config Env Var Names in `ai-service/app/config.py`:** `CIVICFIX_AI_SERVICE_SECRET`, `CIVICFIX_AI_MODEL_PATH`, `CIVICFIX_AI_MAX_CONCURRENCY`, `CIVICFIX_AI_TIMEOUT_SECONDS`, `CIVICFIX_AI_MAX_IMAGE_BYTES`, `CIVICFIX_AI_CONF_THRESHOLD`.
  - **Backend Env Var Names (`VisionTriageProperties`):** `CIVICFIX_AI_VISION_LOCAL_SERVICE_URL`, `CIVICFIX_AI_VISION_LOCAL_SERVICE_SECRET`.

---

## 2. Identified Risks & Deployment Notes

1. **Render Docker Context for `ai-service`:** `ai-service/Dockerfile` uses `COPY requirements.txt .`, `COPY app ./app`, `COPY models ./models`, and `EXPOSE 8001`. When creating/deploying the Render Docker Web Service for `ai-service`, Render **Root Directory** must be set to `ai-service` (with Dockerfile Path `Dockerfile`).
2. **Linux Slim System Libraries (`opencv` / `ultralytics`):** `python:3.12-slim` may require `libgl1` and `libglib2.0-0` if `ultralytics` imports `cv2` without headless OpenCV; verify during the Render Docker build.
3. **CI Workflow Coverage (`.github/workflows/ci.yml`):** Currently runs `backend` (Java 21 + PostGIS 16-3.4) and `frontend` (Node 22 `npm ci`, `npm test`, `npm run build`), and does not yet include a Python `ai-service` pytest job.
4. **PostgreSQL Integration Tests:** Local Windows environment has no PostgreSQL running on `localhost:5433`, so 167 `@SpringBootTest` DB tests cannot pass locally and must be verified by GitHub Actions CI (`postgis/postgis:16-3.4-alpine`).
5. **Unrelated Deletions in Working Tree:** Historical `D` deletions in `docs/audit/` and root must remain unstaged during selective `git add`.

---

## 3. Exact Files Intended for Commit

- **Modified (16):**
  - `backend/src/main/java/com/civicfix/ai/vision/VisionTriageProperties.java`
  - `backend/src/main/java/com/civicfix/ai/vision/pothole/PotholeDetectionService.java`
  - `backend/src/main/java/com/civicfix/complaint/ComplaintRepository.java`
  - `backend/src/main/java/com/civicfix/complaint/ComplaintService.java`
  - `backend/src/main/java/com/civicfix/complaint/dto/PublicMapComplaintResponse.java`
  - `backend/src/test/java/com/civicfix/complaint/PublicMapPrivacyTest.java`
  - `src/components/common/TamilNaduOverviewMap.jsx`
  - `src/components/layout/CitizenLayout.jsx`
  - `src/locales/en.json`
  - `src/locales/ta.json`
  - `src/pages/citizen/CitizenIssueMapPage.jsx`
  - `src/pages/citizen/ReportComplaintPage.jsx`
  - `src/pages/public/LoginPage.jsx`
  - `src/pages/public/PublicMapPage.jsx`
  - `src/services/complaintService.js`
  - `tests/stage26DashboardAndMapRepair.test.js`
- **New / Untracked:**
  - `ai-service/Dockerfile`, `ai-service/README.md`, `ai-service/requirements.txt`, `ai-service/app/*.py`, `ai-service/models/waste_pothole_manhole_yolo11n.pt`, `ai-service/tests/test_ai_service.py` (excluding `__pycache__/` and `.pytest_cache/`)
  - `tests/stage27PublicMapAndPrivacy.test.js`
  - `docs/audit/full-system/CIVICFIX_STAGE2_7_*.md` (12 reports) + `CIVICFIX_STAGE_2_7_PREDEPLOYMENT_AUDIT.md` + `CIVICFIX_STAGE_2_7_FINAL_LOCAL_VERIFICATION.md`
