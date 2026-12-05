# CivicFix — Phase 10 Post-Deployment Repair Report

**Date:** 2026-12-05  
**Base Published Commit:** `585aecd482aa44785af97d54ed71df18ed00ec8c`  
**Mode:** Local Root-Cause Analysis, Surgical Fixes, Automated Verification & Controlled Deployment Preparation (No uncommitted push/deploy executed)

---

## Executive Summary

| Issue | Area | Status | Root Cause Summary | Fix Implemented |
| :--- | :--- | :--- | :--- | :--- |
| **A** | Google Sign-In | **PASS** (Local) | `signInWithGoogle` used only `signInWithPopup` with no `signInWithRedirect` / `getRedirectResult` fallback when popups are blocked or unsupported. | Added `signInWithRedirect` fallback on `auth/popup-blocked` / `auth/operation-not-supported-in-this-environment` and `handleGoogleRedirectResult()` in `src/services/firebaseAuth.js` + mount handler in `src/pages/public/LoginPage.jsx`. |
| **B** | Forgot Password & Resend Verification | **PASS** (Local) | `LoginPage.jsx` swallowed backend resend verification error messages into a generic string. | Preserved `err?.message` in `handleResendVerification` in `src/pages/public/LoginPage.jsx`; verified `ForgotPasswordPage.jsx` routes cleanly through Firebase/backend recovery. |
| **C** | Staff Login Role Confusion | **PASS** (Local) | `LoginPage.jsx` allowed staff accounts (`OFFICER`, `SUPERVISOR`, `WORKER`, `ADMIN`) to sign in on the `Resident Citizen` tab (and vice versa) without warning. | Added explicit tab-boundary validation in `LoginPage.jsx` (`handleSubmit`) that logs out cross-tab sign-ins, auto-switches to the matching tab, and displays a clear role-tab error. |
| **D** | New Email Registration Conflict | **PASS** (Local) | `registerCitizen` created a Firebase Auth account before `createFirebaseSession`; any backend failure (e.g., duplicate phone `ConflictException` or network error) left an orphaned Firebase user, causing subsequent retries to fail with `auth/email-already-in-use`. | Added `firebaseUser.delete()` rollback on backend failure in `src/services/firebaseAuth.js`, and updated `FirebaseAuthService.java` to return an explicit phone-number conflict message. |
| **E** | Officer Assignment Worker Directory | **PASS** (Local) | `OfficerDirectoryController` delegated `ROLE_OFFICER` requests to `SupervisorService.getActiveWorkers`, which treated officers as department-locked supervisors and threw `ForbiddenException` when `principal.getDepartment()` was blank or differed from `departmentFilter`. | Updated `SupervisorService.getActiveWorkers` to allow `ROLE_OFFICER` (alongside `ROLE_ADMIN` and cross-department supervisors) to query active workers with optional department filtering, while keeping non-cross-dept `ROLE_SUPERVISOR` strictly scoped. |
| **F** | Admin User Directory, Audit Ledger & Diagnostics | **PASS** (Local) | `AdminService.getUsers` applied unconditional `query.distinct(true)` inside `Specification` (including count queries and non-joined queries) and uncoalesced `LOWER()` on nullable columns; `GlobalExceptionHandler` logged 500s without `requestId`. | Scoped `query.distinct(true)` to joined select queries only, added `cb.coalesce(..., "")` for nullable columns in `AdminService.java`, and logged `MDC.get("requestId")` in `GlobalExceptionHandler.java`. |
| **G** | Computer Vision Unavailable | **BLOCKED** (External Render Env) | `VisionTriageProperties.java` defaults `enabled=false` and `googleApiKey=""`. Live `/api/health` reported `"aiVision":"DISABLED_OR_UNCONFIGURED"`. | Requires Render backend environment configuration (`AI_VISION_ENABLED=true`, `AI_VISION_PROVIDER=gemini`, `GOOGLE_AI_API_KEY=<key>`). |
| **H** | Tamil Localization (`Intake & Verification Notice`) | **PASS** (Local) | `src/pages/citizen/ReportComplaintPage.jsx` had 8 hardcoded English strings in the `Intake & Verification Notice` panel. | Replaced all hardcoded strings with `t('reportComplaint.intakeNotice*')` keys and added full English & Tamil translations in `src/locales/en.json` and `src/locales/ta.json`. |

---

## Detailed Findings & Changes

### Issue A — Google Sign-In (`PASS` Locally)
- **Files:** `src/services/firebaseAuth.js`, `src/pages/public/LoginPage.jsx`
- **Root Cause:** `firebaseAuthService.signInWithGoogle` called `signInWithPopup(auth, provider)` exclusively. When browser popup blockers or restricted webviews throw `auth/popup-blocked` or `auth/operation-not-supported-in-this-environment`, sign-in failed immediately.
- **Fix:** Added `signInWithRedirect` fallback storing `civicfix_google_redirect_remember` in `sessionStorage`, plus `handleGoogleRedirectResult()` invoked on `LoginPage` mount to complete session exchange with `/api/auth/firebase/session`.
- **External Requirement:** Ensure `civicfix-frontend-qkgw.onrender.com` and `localhost` are listed under Firebase Console → Authentication → Settings → Authorized domains.

### Issue B — Forgot Password & Resend Verification (`PASS` Locally)
- **Files:** `src/pages/public/LoginPage.jsx`, `src/pages/public/ForgotPasswordPage.jsx`
- **Fix:** Preserved `err?.message` in `LoginPage.handleResendVerification` so specific Firebase/backend failure reasons are surfaced to the user rather than masked by a generic fallback string.

### Issue C — Staff Login Tab Role Boundary (`PASS` Locally)
- **Files:** `src/pages/public/LoginPage.jsx`
- **Fix:** After `authService.login(...)` returns the authoritative backend role, `LoginPage` verifies `selectedRole` against `isStaffRole` (`OFFICER`, `SUPERVISOR`, `WORKER`, `ADMIN`). Cross-tab sign-ins call `authService.logout()`, clear `currentUser`, switch `selectedRole` to the appropriate tab, and display a clear instruction banner. Backend RBAC remains authoritative.

### Issue D — New Email Registration Orphaned Firebase Account (`PASS` Locally)
- **Files:** `src/services/firebaseAuth.js`, `backend/src/main/java/com/civicfix/auth/firebase/FirebaseAuthService.java`
- **Fix:**
  1. In `registerCitizen`, `firebaseUser.getIdToken()` and `apiClient.auth.createFirebaseSession(...)` run inside a `try/catch`; on failure, `await firebaseUser.delete()` removes the incomplete Firebase user before rethrowing so retries with the same email do not hit `auth/email-already-in-use`.
  2. Verification email dispatch (`sendEmailVerification`) now runs only after backend registration succeeds.
  3. `FirebaseAuthService.java` throws an explicit phone conflict message (`"An account with this phone number already exists..."`).

### Issue E — Officer Assignment Worker Directory (`PASS` Locally)
- **Files:** `backend/src/main/java/com/civicfix/supervisor/SupervisorService.java`
- **Fix:** Updated `SupervisorService.getActiveWorkers(UserPrincipal principal, String departmentFilter)` to include `ROLE_OFFICER` alongside `ROLE_ADMIN` and cross-department supervisors when resolving `effectiveDept`, preventing spurious `ForbiddenException` errors for officers with null/general department assignments, and added a null-safe guard for the returned worker list.

### Issue F — Admin User Directory, Audit Ledger & Server Error Diagnostics (`PASS` Locally)
- **Files:** `backend/src/main/java/com/civicfix/admin/AdminService.java`, `backend/src/main/java/com/civicfix/common/exception/GlobalExceptionHandler.java`
- **Fix:**
  1. Restricted `query.distinct(true)` in `AdminService.getUsers` to joined queries (`targetRole != null`) excluding `Long.class`/`long.class` count queries.
  2. Wrapped `accountStatus`, `fullName`, `email`, `phone`, `ward`, and `department` in `cb.coalesce(..., "")` for case-insensitive search predicates.
  3. Updated `GlobalExceptionHandler.handleGeneralException` to log `requestId` from SLF4J `MDC` alongside stack traces for Render log correlation.

### Issue G — Computer Vision (`BLOCKED` — External Render Environment)
- **Files Inspected:** `backend/src/main/java/com/civicfix/ai/vision/VisionTriageProperties.java`
- **Status:** Code is intact; feature is disabled in production because Render backend environment variables are not enabled.
- **Required Render Backend Environment Variables:**
  - `AI_VISION_ENABLED=true`
  - `AI_VISION_PROVIDER=gemini`
  - `GOOGLE_AI_API_KEY=<valid Google AI / Gemini API key>`

### Issue H — Tamil Localization on `ReportComplaintPage` (`PASS` Locally)
- **Files:** `src/pages/citizen/ReportComplaintPage.jsx`, `src/locales/en.json`, `src/locales/ta.json`
- **Fix:** Replaced all hardcoded English text in the `Intake & Verification Notice` panel with 11 `reportComplaint.intakeNotice*` translation keys with full English/Tamil parity.

---

## Automated Verification Results

1. **Frontend Unit & Regression Tests (`npm test`):**
   - **Result:** `366` passed, `0` failed, `0` skipped across `59` suites (`tests/*.test.js`).
   - Includes new `tests/postDeploymentRepair.test.js` covering Issues A, B, C, D, and H.
2. **Frontend Production Build (`npm run build`):**
   - **Result:** Succeeded in `4.66s` (`dist/sw.js`, `121` precached entries).
3. **Backend Targeted Non-Mockito Verification (`.\mvnw.cmd test`):**
   - **Compilation:** `244` main Java files + `140` test Java files compiled cleanly.
   - **Executed Suite:** `8` non-Mockito test classes (`AdminControllerTest`, `ClassificationAndTypoToleranceTest`, `DeterministicTriageEngineTest`, `CrossLingualDuplicateDetectionTest`, `DuplicateDetectionEngineTest`, `PriorityRecommendationAndSafetyTest`, `PromptRegistryTest`, `PostDeploymentRepairTest`): **`57` tests run, `0` failures, `0` errors, `0` skipped**.
   - **Scope Note:** `AdminServiceTest` uses `@ExtendWith(MockitoExtension.class)`, which stalls under the sandboxed Java 21 runtime; Mockito/Testcontainers suites were excluded from this local run and should run in CI.

---

## Controlled Deployment Next Steps (Pending Owner Approval)

1. Review local `git diff` and commit the repair changeset.
2. Push to `origin/main` and confirm GitHub Actions CI (including PostGIS and Mockito suites) passes.
3. Configure Render backend environment variables for Issue G (`AI_VISION_ENABLED`, `AI_VISION_PROVIDER`, `GOOGLE_AI_API_KEY`) if Computer Vision is to be enabled.
4. Deploy `civicfix-backend` and `civicfix-frontend` on Render and perform live smoke testing across A–H.
