# CivicFix Stage 2.7 — Deployment Guide (Frontend, Spring Boot Backend & Python AI Service)

**Date:** 2026-12-08  
**Target Platform:** Render (or Docker-compatible container runtime)  
**Current Workspace State:** All Stage 2.7 code is verified locally and ready for authorized commit/push.

---

## 1. Architecture Overview

Stage 2.7 adds an optional/recommended standalone Python FastAPI inference microservice (`ai-service/`) alongside the existing React + Vite static frontend and Java 21 + Spring Boot 3.3 backend:

1. **Frontend (Render Static Site):** `npm ci && npm run build` -> serves `dist/`
2. **Backend (Render Web Service — Java 21 / Maven):** Spring Boot 3.3 with Neon PostgreSQL + PostGIS, Firebase Admin SDK, Neon S3 storage, and optional bridge to `ai-service`
3. **AI Inference Service (Render Web Service — Docker `ai-service/Dockerfile`):** Python FastAPI + `YOLO11n` (`ai-service/models/waste_pothole_manhole_yolo11n.pt`, `5,513,050` bytes)

---

## 2. Deploying the Python FastAPI AI Service (`ai-service/`)

### Container Build
`ai-service/Dockerfile` packages Python, `ai-service/requirements.txt`, `ai-service/app/`, and the local MIT-licensed `YOLO11n` model weights (`ai-service/models/waste_pothole_manhole_yolo11n.pt`).

### Required Environment Variables (`ai-service`)
| Variable | Purpose | Example / Default |
|---|---|---|
| `AI_SERVICE_SECRET` | Shared secret verified against `X-AI-Service-Secret` | `<strong-random-secret>` |
| `AI_MODEL_PATH` | Path to YOLO11n `.pt` weights | `models/waste_pothole_manhole_yolo11n.pt` |
| `AI_MAX_CONCURRENCY` | Max concurrent YOLO inferences | `2` |
| `AI_INFERENCE_TIMEOUT_SEC` | Per-request inference timeout | `15` |
| `AI_MAX_UPLOAD_BYTES` | Max uploaded image payload | `10485760` (10 MB) |

### Health Check
- `GET /health` -> returns `200 OK` with model load status.

---

## 3. Spring Boot Backend Configuration

Configure the following properties / environment variables in Render for the Spring Boot service to enable the local/private FastAPI bridge in `PotholeDetectionService.java` (`VisionTriageProperties`):

| Env Var / Property | Purpose |
|---|---|
| `CIVICFIX_AI_VISION_LOCAL_SERVICE_URL` / `civicfix.ai.vision.local-service-url` | Base URL of deployed `ai-service` (e.g., `https://civicfix-ai-service.onrender.com`) |
| `CIVICFIX_AI_VISION_LOCAL_SERVICE_SECRET` / `civicfix.ai.vision.local-service-secret` | Must match `AI_SERVICE_SECRET` on `ai-service` |

If `localServiceUrl` is unset or `ai-service` is temporarily unreachable, `PotholeDetectionService` automatically falls back to the configured Gemini / deterministic `UNAVAILABLE` path without blocking citizen complaint submission.

---

## 4. Release & Verification Checklist (Run Only After Explicit Authorization)

1. Review `git status --short` and ensure no unintended files or unrelated deletions are staged.
2. Commit Stage 2.7 frontend, backend, `ai-service/`, and `docs/audit/full-system/` changes and push to `origin/main`.
3. Confirm GitHub Actions CI passes (`npm test`, `npm run build`, `mvn test`, `pytest`).
4. Deploy `ai-service` (Docker) -> verify `GET /health`.
5. Deploy Spring Boot backend -> verify `/actuator/health` and `GET /api/complaints/public/map`.
6. Deploy React frontend -> run live smoke checks on `/map`, `/citizen/map`, `/citizen/complaints/new`, and Lighthouse mobile/desktop audits.
