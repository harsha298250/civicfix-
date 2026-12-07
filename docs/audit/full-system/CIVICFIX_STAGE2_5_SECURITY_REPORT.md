# CivicFix Stage 2.5 — Security & Privacy Report

**Date:** 2026-12-07

## Verified Controls
- **Login-Only Google Auth:** `FirebaseAuthService` & `FirebaseAuthenticationFilter` strictly reject unregistered Google emails (`claims.isGoogleProvider()` / `loginOnly`), preventing automatic Citizen enrollment or role assignment; `firebaseAuth.js` signs out temporary Firebase Google sessions on rejection.
- **Registration Boundary:** `RegisterPage.jsx` no longer exposes Google Sign-In/Sign-Up.
- **CSP & CSRF:** `render.yaml` and `SecurityConfig.java` permit only exact Google/Firebase/OSM/OSRM origins (no `*` or `'unsafe-eval'`); `BEARER_AUTH_SUCCESS_ATTR` CSRF protection preserved.
- **Data Privacy:** Public map feeds omit citizen PII/private evidence; EXIF stripped on uploads (`LocalStorageServiceTest` `15/15`); `0` hardcoded secrets in `backend/src/main`.
