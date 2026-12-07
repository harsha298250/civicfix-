# CivicFix Stage 2.4 — Authentication Report

**Status:** PASS (Local CSP & Backend Rejection) / BLOCKED (Live Google OAuth Sign-In Until Render Deploy)  
**Date:** 2026-12-07

## Problem & Root Cause
- Production `/login` returned `Google Sign-In failed (auth/internal-error)` because Render's CSP (`render.yaml`, `SecurityConfig.java`) blocked `https://apis.google.com/js/api.js` (`script-src 'self'`) and omitted `frame-src` (`https://civicfix-15ee3.firebaseapp.com`, `https://accounts.google.com`) and `connect-src` (`https://www.googleapis.com`, `https://apis.google.com`).

## Implementation & Verification
- Updated CSP in `render.yaml` and `SecurityConfig.java` without wildcards or `'unsafe-eval'`.
- Verified in local Chrome (`http://127.0.0.1:4173/login`): **`0` CSP violations**, `apis.google.com/js/api.js` (`200`), `civicfix-15ee3.firebaseapp.com/__/auth/iframe` (`200`), zero `auth/internal-error`.
- Verified Email/Password endpoint (`POST .../accounts:signInWithPassword` → `400 INVALID_LOGIN_CREDENTIALS`) and live backend rejection (`GET /api/auth/me` → `401`, `POST /api/auth/firebase/session` invalid token → `401`).
- Updated `ForgotPasswordPage.jsx` (`60s` resend cooldown) and `ResetPasswordPage.jsx` (`verifyPasswordResetCodeToken` pre-check).
- **Operator Checklist:** Commit/push `render.yaml` & `SecurityConfig.java`, deploy to Render, verify `civicfix-frontend-qkgw` Headers tab matches `render.yaml` CSP, then complete a real Google Sign-In check on `/login`.
