# CivicFix — Critical Production Authentication & Backend Connectivity Repair Report

**Date:** 2026-12-07  
**Workspace:** `C:\Users\harsh\Downloads\stitch_civicfix_ai_platform_design`  
**Live Frontend Inspected:** `https://civicfix-frontend-qkgw.onrender.com`  
**Live Backend Inspected:** `https://civicfix-backend-wx6m.onrender.com`  
**Git Base Commit:** `f25489ab25ad1334086a648616e98fc165d8038b` (Local fixes uncommitted pending owner deployment approval)

---

## 1. Exact Root Cause of the Offline Banner & `Municipal Backend Unreachable`

1. **15-Second Client Abort Timeout vs. ~208s Render Cold-Start Time:**
   - `src/services/apiClient.js` defaulted `timeoutMs = options.timeout || 15000` (15 seconds) for all requests, including bootstrap `GET /api/auth/me` (`AppContext.jsx`) and `GET /api/health` (`LoginPage.jsx`).
   - When `civicfix-backend` on Render spins down after inactivity, cold-start initialization takes up to ~208 seconds (`Started CivicFixApplication in 208.7 seconds` observed in Render deploy logs).
   - Consequently, `GET /api/auth/me` and `GET /api/health` aborted at `15s` (`status: 408`), causing `authService.checkSession()` to throw `isServerUnreachable = true`, which triggered `setServerUnreachable(true)` (`Application is currently offline. Municipal server cannot be reached.`) and `backendStatus.online = false` (`Municipal Backend Unreachable`).
2. **Stale `serverUnreachable` State:**
   - `LoginPage.jsx` only probed `/api/health` once on mount (no wake-up retry) and never cleared `AppContext`'s `serverUnreachable` when `/api/health` or `authService.login()` subsequently succeeded.

---

## 2. Exact Live Diagnostic Results (Phase 1)

| Endpoint | HTTP Status | Response Time | Key Headers / Redacted Body |
| :--- | :---: | :---: | :--- |
| `GET /api/health` | `200 OK` | `1.005s` | `access-control-allow-origin: https://civicfix-frontend-qkgw.onrender.com`, `access-control-allow-credentials: true`, `{"status":"UP","components":{"database":"UP","storage":"NEON_S3_CONFIGURED","email":"RESEND_CONFIGURED","aiVision":"ENABLED"}}` |
| `GET /api/public/features` | `200 OK` | `0.682s` | `{"success":true,"data":{"visionEnabled":true,"visionProviderName":"Google Gemini"}}` |
| `GET /api/auth/csrf` | `200 OK` | `0.229s` | `{"success":true,"data":{"headerName":"X-XSRF-TOKEN","parameterName":"_csrf","token":"<REDACTED>"}}`; `Set-Cookie: XSRF-TOKEN=<REDACTED>; Path=/; Secure` (no `SameSite=None`) |
| `GET /api/auth/me` (unauth) | `401 Unauthorized` | `0.234s` | `{"status":401,"error":"Unauthorized","message":"Full authentication is required to access this municipal resource."}`; `Set-Cookie: CIVICFIX_SESSION=<REDACTED>; Path=/; Secure; HttpOnly; SameSite=None` |

- **Frontend Production API Base URL Check:** Inspected live bundle `/assets/index-Bv0Ho3sU.js` at `https://civicfix-frontend-qkgw.onrender.com/login`. Confirmed compiled API base URL is `https://civicfix-backend-wx6m.onrender.com/api` (no `localhost` or stale URL).

---

## 3. Root Cause of Sign-In Not Redirecting & Cross-Site Cookie / CSRF Findings

1. **Cold-Start Timeout During `POST /api/auth/firebase/session`:**
   - When the backend is waking up (> 15s), `exchangeFirebaseSession(idToken)` in `src/services/firebaseAuth.js` timed out at `15s` (`status: 408`). `exchangeFirebaseSession` did not classify `408` as a wake-up/unavailable error, and `LoginPage.jsx` caught the failure and reset `loading = false` (`Verifying Credentials...` → back to login form without redirect).
2. **Cross-Site `document.cookie` Blindness & Logout Order:**
   - `civicfix-frontend-qkgw.onrender.com` and `civicfix-backend-wx6m.onrender.com` are cross-site (`onrender.com` is on the Public Suffix List). `getCookie('XSRF-TOKEN')` in `apiClient.js` reads `document.cookie` on the frontend origin and therefore always returned `null` for backend-set `XSRF-TOKEN` cookies.
   - While authenticated Firebase requests carry `Authorization: Bearer <idToken>` (which `SecurityConfig.java` exempts from CSRF), `authService.logout()` previously called `firebaseAuthService.signOut()` **before** `apiClient.auth.logout()`, stripping the `Bearer` token and leaving `POST /api/auth/logout` without either `Bearer` or `X-XSRF-TOKEN`.
   - **Browser Third-Party Cookie Resilience:** Because `FirebaseAuthenticationFilter` authenticates requests bearing `Authorization: Bearer <Firebase ID token>`, keeping `auth.currentUser` signed in until after backend logout and attaching `Bearer <idToken>` preserves authentication even when browsers block third-party `CIVICFIX_SESSION` cookies.

---

## 4. Firebase Authentication vs. Backend Session Result

- Firebase client SDK (`civicfix-15ee3`) authenticates credentials client-side and issues an ID token; backend `FirebaseAuthService` / `FirebaseAuthenticationFilter` verifies it via Firebase Admin SDK (`civicfix-15ee3`).
- `apiClient.js` now caches the CSRF token returned in the JSON body of `GET /api/auth/csrf` (`cachedCsrfToken`) as a cross-site fallback alongside `getCookie('XSRF-TOKEN')`, and uses a `45000ms` timeout on `/health`, `/auth/me`, `/auth/login`, `/auth/google`, and `/auth/firebase/session`.

---

## 5. Files Changed and Why

- `src/services/apiClient.js` — Added `cachedCsrfToken` from `/api/auth/csrf` JSON response (including 403 retry path) and increased auth/health timeouts to `45000ms` (default `25000ms`).
- `src/services/authService.js` — Reordered `logout()` to call `apiClient.auth.logout()` before `firebaseAuthService.signOut()` so `Authorization: Bearer` is preserved.
- `src/services/firebaseAuth.js` — Handled `status === 408` in `exchangeFirebaseSession` with a clear backend wake-up message.
- `src/pages/public/LoginPage.jsx` — Cleared `serverUnreachable` on health/login/Google success, added 6s wake-up health retry, updated `@civicfix.gov` tab hint, and localized remaining English strings.
- `src/locales/en.json` & `src/locales/ta.json` — Added 9 bilingual `auth.*` keys (`rememberMe`, `orContinueWith`, `continueWithGoogle`, `connectingGoogle`, `backendConnected`, `backendUnreachable`, `backendWaking`, `firebaseEmailHint`, `standardIdentifierHint`, `staffAccountTabHint`).
- `src/pages/NotFoundPage.jsx` — Fixed `TypeError: Cannot read properties of null (reading 'role')` by checking `(currentUser || currentPersona)?.role` and routing unauthenticated visitors to `/login`.
- `src/components/layout/PublicLayout.jsx` — Compacted mobile header (`hidden sm:inline-flex` on `InstallPwaButton`, `hidden sm:inline` on `Report New Defect` label) to eliminate `375px` / `430px` wrapping and clipping.
- `tests/criticalAuthRepair.test.js` — Added regression tests for all fixes above.
- `tests/supervisorAuthorizationAndRouting.test.js` — Updated assertion to match localized `t('auth.staffAccountTabHint')`.

---

## 6. Five-Role, Password Reset, CORS, CSRF & Cookie Results

- **CORS, CSRF & Cookies (Verified Live via `curl.exe`):**
  - `access-control-allow-origin: https://civicfix-frontend-qkgw.onrender.com` and `access-control-allow-credentials: true` present on all tested endpoints.
  - `CIVICFIX_SESSION` has `Secure; HttpOnly; SameSite=None`. `XSRF-TOKEN` is issued in both cookie and `/api/auth/csrf` JSON body.
- **Five-Role Boundaries & Password Reset / Resend Verification:**
  - Verified locally via unit/regression suites (`tests/supervisorAuthorizationAndRouting.test.js`, `tests/postDeploymentRepair.test.js`, `tests/forgotPassword.test.js`, `tests/criticalAuthRepair.test.js`, `PostDeploymentRepairTest.java`).
  - **Live Authenticated 5-Role & Gemini Browser Verification:** Not executed in live production during this pass because Chrome DevTools remote debugging was unavailable in Phase 1 and no synthetic production credentials were supplied.

---

## 7. Backend & Frontend Test Results

- **Frontend Full Suite (`npm test`):** **`380` passed, `0` failed, `0` skipped** across **`61` suites** (`node --test`).
- **Frontend Production Build (`npm run build`):** Succeeded in **`7.85s`** (`dist/sw.js`, `121` precached entries).
- **Backend Compilation & Targeted Non-Mockito Suite (`.\mvnw.cmd test`):** `244` main and `141` test Java files compiled cleanly; **`59` tests passed (`0` failures, `0` errors, `0` skipped)** across `9` classes (`AdminControllerTest`, `CitizenWorkflowSuggestionTest`, `ClassificationAndTypoToleranceTest`, `DeterministicTriageEngineTest`, `CrossLingualDuplicateDetectionTest`, `DuplicateDetectionEngineTest`, `PriorityRecommendationAndSafetyTest`, `PromptRegistryTest`, `PostDeploymentRepairTest`).
- **Scope Note:** Mockito/Testcontainers backend tests (`AdminServiceTest`, etc.) were not executed in the local Java 21 sandbox and require GitHub Actions CI.

---

## 8. Frontend-to-Backend Communication, External Dependencies & Deployment Readiness

- **Are Frontend & Backend Genuinely Communicating?** **Yes.** Live `GET /api/health` (`200 OK`), `GET /api/public/features` (`200 OK`), `GET /api/auth/csrf` (`200 OK`), and `GET /api/auth/me` (`401` unauthenticated) all respond with valid CORS credentials headers for `https://civicfix-frontend-qkgw.onrender.com`.
- **Remaining External Dependencies:**
  1. Ensure `civicfix-frontend-qkgw.onrender.com` is listed in Firebase Console → Authentication → Settings → Authorized domains.
  2. Render Free/Starter plan cold starts (~150–210s) mean the very first request after spin-down can exceed `45s` unless an external uptime ping or paid always-on instance is used.
- **Deployment Readiness:** Local fixes are verified and ready for owner approval to commit, push to `origin/main`, run full GitHub Actions CI, and redeploy `civicfix-frontend` on Render (note: live frontend is currently still on `index-Bv0Ho3sU.js` from before these local edits and before the previous CDN cache settled).
