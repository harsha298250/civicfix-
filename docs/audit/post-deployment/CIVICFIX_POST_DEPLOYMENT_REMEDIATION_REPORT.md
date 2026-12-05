# CIVICFIX — POST-DEPLOYMENT END-TO-END FAILURE INVESTIGATION & REMEDIATION REPORT

**Date:** 2026-12-05  
**Workspace:** `C:\Users\harsh\Downloads\stitch_civicfix_ai_platform_design`  
**Base Commit:** `be0c51c6c782e36909c7fc82f4988617208a024d` (`main`)  
**Change Control:** Local fixes and regression tests only (`0` commits, `0` pushes, `0` deployments, `0` migrations, `0` production DB/env edits)

---

## 1. Executive Summary

Investigation across the React/Vite frontend and Spring Boot/PostgreSQL backend confirmed the root causes behind the post-deployment failures reported across Authentication (`A`/`E`), Worker Navigation (`B`), Officer Worker Assignment (`D`), Admin Dashboard (`G`), Audit Ledger (`H`), Platform Activity (`I`), and the Admin Environment Banner (`J`), while verifying intended behavior for Vision (`F`) and Media Privacy (`K`) and documenting external Render/Firebase configuration dependencies.

---

## 2. Issue-by-Issue Investigation, Root Cause & Status (Issues A–K)

| Issue | Reported Failure / Screenshot Symptom | Status | Root Cause & Action |
|---|---|---|---|
| **A. Firebase Login (`auth/internal-error`)** | `Firebase: Error (auth/internal-error).` on sign-in | `EXTERNAL CONFIGURATION REQUIRED` / `CONFIRMED AND FIXED` *(error mapping)* | `firebaseAuth.js` (`mapFirebaseAuthError`) lacked `auth/internal-error`, `auth/missing-email`, and action-code cases, surfacing raw SDK codes. Added safe error mapping in [firebaseAuth.js](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/src/services/firebaseAuth.js). Live `auth/internal-error` also requires checking Render Static Site `VITE_FIREBASE_*` env vars and Firebase Console Auth Providers + Authorized Domains (`civicfix-frontend-qkgw.onrender.com`). |
| **B. Worker Navigation & Task Ops** | `Task Details`, `Update Progress / Blocker`, `Submit Repair Evidence` clickable with 0 tasks | `CONFIRMED AND FIXED` | When `activeTaskId` was `null`, [WorkerLayout.jsx](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/src/components/layout/WorkerLayout.jsx) linked all three items back to `/worker/tasks` (same page). Disabled task-scoped links (`aria-disabled="true"`) until a task exists; empty assignments render an honest empty state. |
| **C. Role Isolation & Staff Login** | Staff account accessing Worker workspace | `CONFIRMED — DESIGNED / VERIFIED` | [App.jsx](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/src/App.jsx#L197) intentionally grants `ADMIN` multi-portal access (`allowedRoles={['WORKER', 'ADMIN']}`), while `CITIZEN`, `WORKER`, `OFFICER`, and `SUPERVISOR` are isolated. Backend `SecurityConfig`, `ComplaintService`, and [OfficerDirectoryController.java](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/backend/src/main/java/com/civicfix/officer/OfficerDirectoryController.java) enforce authoritative server-side RBAC. |
| **D. Officer Worker Assignment** | `Cannot assign complaint to field technician in 'DISABLED' status` / `Target field worker not found.` | `CONFIRMED AND FIXED` | [officerService.js](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/src/services/officerService.js) hardcoded `VERIFIED_FIELD_WORKERS` (seed `Marcus Chen` disabled in `prod` by `ProductionSafetyGuard`, and fake `David Kalu`), and `OFFICER` lacked a backend worker directory endpoint. Added `GET /api/officer/workers` ([OfficerDirectoryController.java](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/backend/src/main/java/com/civicfix/officer/OfficerDirectoryController.java)), wired `officerService.getFieldWorkers()` to live `ACTIVE` DB workers, and updated [ComplaintReviewPage.jsx](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/src/pages/officer/ComplaintReviewPage.jsx) and [SupervisorEscalationsPage.jsx](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/src/pages/supervisor/SupervisorEscalationsPage.jsx). |
| **E. Password Recovery & Email** | Generic confirmation shown, recovery email not arriving | `CONFIRMED AND FIXED` / `EXTERNAL CONFIGURATION REQUIRED` | [application-prod.yml](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/backend/src/main/resources/application-prod.yml) lacked `auth.password-reset.app-base-url` (defaulted to `localhost:5173` in `application.yml`) and defaults `CIVICFIX_OUTBOX_SCHEDULER_ENABLED:false`. Added `https://civicfix-frontend-qkgw.onrender.com` default in `application-prod.yml` and preserved `auth/user-not-found` enumeration safety in `firebaseAuth.js`. Render must set `CIVICFIX_OUTBOX_SCHEDULER_ENABLED=true` and valid `RESEND_API_KEY` / `RESEND_FROM_EMAIL`. |
| **F. Computer Vision Unavailable** | `Computer vision pothole detection is unavailable (provider is disabled or unconfigured).` | `NOT REPRODUCED` *(Intended Advisory)* | Live `/api/health` confirms `"aiVision":"DISABLED_OR_UNCONFIGURED"`. [ComplaintReviewPage.jsx](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/src/pages/officer/ComplaintReviewPage.jsx#L720-L727) accurately displays advisory status while preserving manual officer review. |
| **G. Admin Dashboard 500 & Zeroes** | Internal server error + `0` users, approvals, audit events, complaints | `CONFIRMED AND FIXED` | `UserRepository.findUsersWithFilters` and `AuditLogRepository.findLogsWithFilters` used `(:param IS NULL OR LOWER(col) = LOWER(:param))`, which fails in **Hibernate 6 + PostgreSQL** (`LOWER(bytea)` / untyped `null` -> HTTP `500`). Replaced both with `JpaSpecificationExecutor` predicates in [AdminService.java](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/backend/src/main/java/com/civicfix/admin/AdminService.java), [UserRepository.java](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/backend/src/main/java/com/civicfix/user/UserRepository.java), and [AuditLogRepository.java](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/backend/src/main/java/com/civicfix/audit/AuditLogRepository.java). Updated [AdminDashboard.jsx](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/src/pages/admin/AdminDashboard.jsx) to use `Promise.allSettled` and display `'Unavailable'` instead of `0` on failure. |
| **H. Audit Ledger & Export `(0)`** | Internal server error, `Export Audit Ledger (0)`, "Immutable" claim | `CONFIRMED AND FIXED` | Fixed PostgreSQL HTTP `500` via `AuditLogRepository` `Specification` queries, renamed heading to `System Audit Event Ledger` in [AuditLogsPage.jsx](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/src/pages/admin/AuditLogsPage.jsx) (since DB has no append-only trigger), and wired paginated CSV export using `downloadAuditLogsCsv` (formula-injection protected). |
| **I. Platform Activity & Analytics** | Live-looking baseline numbers alongside internal server error | `CONFIRMED AND FIXED` | [PlatformActivityPage.jsx](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/src/pages/admin/PlatformActivityPage.jsx) hardcoded `94%`, `'18 Active Crews'`, `'14,290 classifications run'`, and static 24h bars while audit export hit the `AuditLogRepository` `500`. Replaced baseline constants with real `Promise.allSettled` calls (`/api/health`, `/api/admin/dashboard/summary`, `/api/admin/analytics/summary`, `/api/admin/users?role=WORKER&status=ACTIVE`) and honest `'Unavailable'` states. |
| **J. `DEMO & STAGING ENVIRONMENT` Banner** | Production admin shows `DEMO & STAGING ENVIRONMENT` | `CONFIRMED AND FIXED` | [AdminLayout.jsx](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/src/components/layout/AdminLayout.jsx#L166-L170) hardcoded the banner. Updated to derive from `import.meta.env.VITE_DEMO_MODE === 'true'` (`DEMO & STAGING ENVIRONMENT`) vs `import.meta.env.PROD` (`PRODUCTION ENVIRONMENT`). |
| **K. Complaint Media & Privacy** | Evidence photo linkage & privacy | `NOT REPRODUCED` *(Verified by Code)* | `ComplaintService` isolates uploaded files under `complaints/{complaintId}` with `StorageService` EXIF/GPS sanitization (`LocalStorageServiceTest` `15/15` PASS) and `enforceReadPermission` on photo/evidence endpoints. |

---

## 3. Files Changed / Added (Local Workspace Only)

- **Backend Modified:** `AuditLogRepository.java`, `UserRepository.java`, `AdminService.java`, `application-prod.yml`, `AdminServiceTest.java`
- **Backend Added:** `OfficerDirectoryController.java`, `PostDeploymentRemediationTest.java`
- **Frontend Modified:** `firebaseAuth.js`, `WorkerLayout.jsx`, `apiClient.js`, `officerService.js`, `ComplaintReviewPage.jsx`, `SupervisorEscalationsPage.jsx`, `AdminLayout.jsx`, `AdminDashboard.jsx`, `AuditLogsPage.jsx`, `PlatformActivityPage.jsx`, `officerService.test.js`
- **Frontend Added:** `tests/postDeploymentFixes.test.js`

---

## 4. Tests Executed & Exact Results

| Suite | Command | Scope & Result |
|---|---|---|
| **Frontend Unit & Component Tests** | `npm test` | **`361 / 361` passed** (`58` suites, `0` failed, `0` skipped, `0` cancelled, `3092.24 ms`) |
| **Frontend Production Build** | `npm run build` | **`0` warnings**, `6.93 s`, PWA `121 entries (6070.14 KiB)` |
| **Backend Compilation & Non-Mockito / Non-DB Suite** | `.\mvnw.cmd test` (`70` classes) | Compiled `244` main + `139` test Java files; **`422 / 422` passed** (`0` failures, `0` errors, `0` skipped, `47.766 s`) |

> **Honest Scope Classification:** Local backend run covers pure unit and `@SpringJUnitWebConfig` tests (`422/422` PASS). Mockito (`37` classes) and `@SpringBootTest` PostgreSQL (`27` classes, including live PostgreSQL `Specification` execution for `AdminService` / `AuditLogRepository` / `UserRepository`) + `NeonS3StorageLiveIntegrationTest` require Linux CI / PostgreSQL and were not run against production Neon.

---

## 5. Remaining Owner / External Configuration Actions Before Redeploy

1. **Firebase Auth Console & Render Frontend Env (`Issue A`):** Verify `VITE_FIREBASE_API_KEY`, `VITE_FIREBASE_AUTH_DOMAIN`, `VITE_FIREBASE_PROJECT_ID`, and `VITE_FIREBASE_APP_ID` on `civicfix-frontend` Render Static Site, ensure Email/Password & Google providers are enabled in Firebase Console, and confirm `civicfix-frontend-qkgw.onrender.com` is in Firebase **Authorized Domains**.
2. **Email Outbox Scheduler (`Issue E`):** Set `CIVICFIX_OUTBOX_SCHEDULER_ENABLED=true` and verify `RESEND_API_KEY` + verified `RESEND_FROM_EMAIL` on `civicfix-backend` if Resend outbox delivery is expected in production.
3. **Controlled Deployment:** Review local diff, commit, push to `origin/main` (let CI run full PostgreSQL + Mockito suite), and redeploy `civicfix-backend` (`SPRING_FLYWAY_TARGET=34`) and `civicfix-frontend-qkgw`.
