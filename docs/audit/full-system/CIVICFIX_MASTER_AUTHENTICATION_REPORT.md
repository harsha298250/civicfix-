# CivicFix — Master Authentication Report

**Date:** 2026-12-07  
**Firebase Project:** `civicfix-15ee3`

---

## 1. Google Sign-In (`auth/internal-error`) Diagnosis
- **Observed Live Behavior (`https://civicfix-frontend-qkgw.onrender.com/login`):**
  - Clicking `"Continue with Google"` triggered `GET https://apis.google.com/js/api.js?onload=...` → **`[csp]`** blocked by `script-src 'self'`.
  - Firebase `signInWithPopup` failed with `auth/internal-error`, fell back to `signInWithRedirect`, navigated through `civicfix-15ee3.firebaseapp.com/__/auth/handler` (`200`) and `accounts.google.com/o/oauth2/auth` (`302`), and on return to `/login` was blocked again by `script-src 'self'`.
  - Firebase project config (`getProjectConfig` `200`) and Google OAuth Web Client (`222601974230-...apps.googleusercontent.com`) were confirmed active.
- **Repair:** Updated CSP in `render.yaml` and `SecurityConfig.java` (`script-src`, `frame-src`, `connect-src`). **Deployment to Render is pending owner authorization.**

## 2. Email/Password & Invalid Token Verification
- **Live Email/Password Probe (`POST identitytoolkit.googleapis.com/v1/accounts:signInWithPassword`):** `400 INVALID_LOGIN_CREDENTIALS` with clean UI error (`"Invalid email address or password..."`), proving email/password Firebase auth is unaffected by CSP.
- **Live Invalid Session Probe (`POST /api/auth/firebase/session` with invalid token):** **`401`** rejected.
- **Unauthenticated `/api/auth/me`:** **`401`** rejected.

## 3. Admin Staff Provisioning & Password Reset
- **Staff Creation (`AdminService.createStaff`, `FirebaseStaffIdentityService`, `StaffActivationService`):** **SOURCE-VERIFIED** (email normalization, duplicate checks in PostgreSQL & Firebase, compensating `deleteIdentityQuietly` rollback, `syncActivationPasswordAndVerify` on activation). Live Firebase Admin SDK execution **BLOCKED** locally (no service account JSON on workstation).
- **Password Reset (`ForgotPasswordPage.jsx`, `ResetPasswordPage.jsx`, `firebaseAuth.js`):** Added `60s` resend cooldown (`auth.resendResetLink` in EN/TA), `verifyPasswordResetCodeToken` pre-validation on mount for Firebase `oobCode`, and `autoComplete="new-password"`. Live email delivery **NOT TESTED** (no staging inbox mutation).
