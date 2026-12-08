# CivicFix Stage 2.7 — Security & Privacy Engineering Report

**Date:** 2026-12-08  
**Scope:** Stage 2.7 Public Community Map, Python FastAPI AI Service, Spring Boot AI Bridge, and Mobile UI  

---

## 1. Executive Summary

Stage 2.7 preserves all existing Spring Security, Firebase Authentication, CSRF, CORS, and EXIF/PII protection controls while introducing two new trust boundaries:
1. **Unauthenticated & Authenticated Public Community Map (`GET /api/complaints/public/map`)** with zero reporter PII exposure.
2. **Spring Boot -> Python FastAPI AI Inference Bridge (`POST /analyze`)** protected by shared-secret header authentication (`X-AI-Service-Secret`), strict MIME/size validation, EXIF stripping, and concurrency/timeout limits.

All Stage 2.7 security unit tests pass (`Gate1SecurityAndCsrfUnitTest` 3/3, `Stage2SecurityAndFilterRegressionTest` 5/5, `PublicMapPrivacyTest` 4/4, `ImagePrivacyPreprocessorTest` 4/4, and Python `test_ai_service.py` 5/5).

---

## 2. Public Community Map Privacy Controls

- **Zero Reporter PII:** `PublicMapComplaintResponse` exposes only public civic fields:
  - `id`, `category`, `title`, `description`, `ward`, `priority`, `status`, `latitude`, `longitude`, `locationUnavailable`, `createdAt`.
  - **Excluded:** `citizenId`, `citizenEmail`, `citizenName`, `phone`, `firebaseUid`, `address`, `workerNotes`, `internalNotes`, and `deletedAt`.
- **Coordinate Handling:** Civic issue coordinates are returned at `scale=4` (~11 m precision) so community members can inspect and locate public hazards on the shared map, while null-coordinate complaints are preserved with `locationUnavailable: true` rather than fabricating coordinates.
- **Soft-Delete Enforcement:** `ComplaintRepository.findAllForPublicMap` and `findAllForPublicMapByStatus` respect `@SQLRestriction("deleted_at IS NULL")`, ensuring soft-deleted or withdrawn complaints never leak to the public map.
- **Verification:** `PublicMapPrivacyTest` (`4/4` PASS) verifies PII exclusion, null-coordinate `locationUnavailable` flag behavior, and public visibility across all citizens.

---

## 3. Python FastAPI AI Service Security Hardening

| Control | Implementation | Location |
|---|---|---|
| **Shared-Secret Auth** | Validates `X-AI-Service-Secret` when configured | `ai-service/app/main.py`, `PotholeDetectionService.java` |
| **Upload Size Limit** | Enforces max file size (default 10 MB) and rejects empty payloads (`400`) | `ai-service/app/image_processing.py` |
| **Image Integrity Validation** | Decodes via Pillow `Image.open(...).verify()` and rejects corrupt/non-image payloads (`400`) | `ai-service/app/image_processing.py` |
| **EXIF Metadata Stripping** | Re-encodes/strips EXIF tags (GPS/camera serials) before inference | `ai-service/app/image_processing.py` |
| **Concurrency & Timeout Guards** | `asyncio.Semaphore` bounds concurrent YOLO inferences; timeout returns deterministic `504` | `ai-service/app/main.py` |
| **Spring Boot Fallback** | Unreachable/invalid AI responses fall back cleanly to Gemini / `UNAVAILABLE` without crashing complaint submission | `PotholeDetectionService.java` |

---

## 4. Verification Summary

- **Backend Security & Privacy Suites (Maven `task-9884`):**
  - `Gate1SecurityAndCsrfUnitTest`: `3/3` PASS
  - `Stage2SecurityAndFilterRegressionTest`: `5/5` PASS
  - `PublicMapPrivacyTest`: `4/4` PASS
  - `ImagePrivacyPreprocessorTest`: `4/4` PASS
- **Python AI Service Tests (`task-9867`):**
  - `pytest -v tests/test_ai_service.py`: `5/5` PASS (includes oversized/corrupt/empty image rejection and secret validation).
- **Frontend Security & Sanitization (`task-9944`):**
  - `npm test`: `411/411` PASS across `67` suites (no `dangerouslySetInnerHTML`, no leaked credentials, safe Leaflet coordinate guards).
