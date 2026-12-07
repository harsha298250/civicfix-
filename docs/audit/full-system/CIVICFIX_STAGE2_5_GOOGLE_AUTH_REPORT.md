# CivicFix Stage 2.5 — Google Authentication Report

**Date:** 2026-12-07

## 1. Root Cause of `auth/internal-error` & CSP Fix
- Deployed Render CSP (`render.yaml`, `SecurityConfig.java`) blocked `https://apis.google.com/js/api.js` and omitted `frame-src` (`https://civicfix-15ee3.firebaseapp.com`, `https://accounts.google.com`) and `connect-src` (`https://www.googleapis.com`, `https://apis.google.com`).
- Local Chrome verification (`http://127.0.0.1:4173/login`): **`0` CSP violations**, `apis.google.com/js/api.js` (`200`), `civicfix-15ee3.firebaseapp.com/__/auth/iframe` (`200`), zero `auth/internal-error`.

## 2. Login-Only Enforcement & Removal from Enrollment
- **`FirebaseTokenClaims.java`, `FirebaseSessionRequest.java`, `FirebaseAuthService.java`, `FirebaseAuthenticationFilter.java`:** Added `isGoogleProvider()` (`firebase.sign_in_provider == "google.com"`) and `loginOnly` flag; unregistered Google Sign-In attempts are strictly rejected (`401`: `"Your Google account is not registered with CivicFix. Please use your registered account or contact the administrator."`) without creating any Citizen profile.
- **`src/services/firebaseAuth.js`:** `signInWithGoogle` and `handleGoogleRedirectResult` pass `loginOnly: true` and immediately call `firebaseSignOut(auth)` if the backend rejects the account.
- **`src/pages/public/RegisterPage.jsx`:** Removed `"Continue with Google"` button, Google divider, `googleLoading`, `handleGoogleRedirectResult`, and Google Identity Services script loader.

## 3. Verification
- Backend `Stage2SecurityAndFilterRegressionTest`: **`5/5` PASS** (including `googleSignInRemainsLoginOnlyWithoutAutoProvisioning`).
- Frontend `npm test`: verified `RegisterPage.jsx` does not expose Google registration.
- **Pending Owner Action:** Deploy updated `render.yaml` & `SecurityConfig.java` to Render and test live Google Sign-In on `https://civicfix-frontend-qkgw.onrender.com/login`.
