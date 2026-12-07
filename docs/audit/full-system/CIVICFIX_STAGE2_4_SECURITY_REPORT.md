# CivicFix Stage 2.4 — Security Report

**Status:** PASS  
**Date:** 2026-12-07

## Controls Verified
- **CSRF & Bearer Exemption (`SecurityConfig.java`):** Strict `BEARER_AUTH_SUCCESS_ATTR` check preserved; invalid Bearer tokens with cookie sessions cannot bypass CSRF.
- **Content Security Policy (`render.yaml`, `SecurityConfig.java`):** Minimum required Google/Firebase/OSM/OSRM origins only; zero `*` or `'unsafe-eval'`; `frame-ancestors 'none'`, `object-src 'none'`.
- **XSS & Privacy:** `escapeHtml(...)` applied to all Leaflet popup fields; public map feed excludes citizen PII/evidence; EXIF stripped on uploads (`LocalStorageServiceTest` `15/15`, `ImagePrivacyPreprocessorTest` `4/4`); `0` hardcoded secrets in `backend/src/main`.
- **Live Auth Guard:** `GET /api/auth/me` (`401`) and `POST /api/auth/firebase/session` invalid token (`401`) verified on `civicfix-backend-wx6m.onrender.com`.
