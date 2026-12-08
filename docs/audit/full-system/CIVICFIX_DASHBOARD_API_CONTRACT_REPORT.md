# CIVICFIX DASHBOARD CRASH — API CONTRACT & PRODUCTION DIFFERENCE REPORT

**Date:** 2026-12-08  
**Workspace:** `C:\Users\harsh\Downloads\stitch_civicfix_ai_platform_design`

## 1. Citizen Dashboard Initialization API Contracts

| Endpoint | Method | Auth | Expected Shape | Backend Actual Shape | Consumer |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `/api/auth/me` | `GET` | Session cookie / Bearer | `ApiResponse<UserResponse>` (`id, name, email, role, roles, ward, accountStatus`) | `200` `ApiResponse<UserResponse>` or `401` | `authService.checkSession` -> `AppContext` -> `RoleRoute` |
| `/api/complaints?size=200` | `GET` | Authenticated `CITIZEN` | `ApiResponse<PagedResponse<ComplaintResponse>>` (`data.content[]`) | `PagedResponse` (`content[]`, default `size=15` unless overridden) | `complaintService.getAll({ size: 200 })` -> `AppContext` |
| `/api/complaints/public/map` | `GET` | Public | `ApiResponse<List<PublicMapComplaintResponse>>` | `List<PublicMapComplaintResponse>` (`latitude, longitude, locationSuppressed` under `k=5`) | `CitizenDashboard` `Community Feed` & `CitizenIssueMapPage` |
| `/api/notifications` | `GET` | Authenticated | `ApiResponse<PagedResponse>` (`content, page, size, totalElements, totalPages, last`) | `PagedResponse` | `AppContext.refreshNotifications` |
| `/api/notifications/unread-count` | `GET` | Authenticated | `ApiResponse<Long>` | `ApiResponse<Long>` | `AppContext.refreshUnreadCount` -> `CitizenLayout` badge |

## 2. Local vs. Production Environment Comparison
- **Frontend API Base URL:** Production (`render.yaml`) sets `VITE_API_BASE_URL=https://civicfix-backend-wx6m.onrender.com/api`; local `dist/` built without `VITE_API_BASE_URL` uses same-origin `/api`.
- **Auth Cookies & CSRF:** Production uses `SameSite=None; Secure; HttpOnly` cross-origin cookies (`civicfix-frontend-qkgw.onrender.com` -> `civicfix-backend-wx6m.onrender.com`) + `X-XSRF-TOKEN` / Firebase Bearer fallback.
- **CSP & CORS:** Production CSP (`render.yaml` & `SecurityConfig.java`) allows `civicfix-backend-wx6m.onrender.com`, `apis.google.com`, `civicfix-15ee3.firebaseapp.com`, `accounts.google.com`, `router.project-osrm.org`, and `*.tile.openstreetmap.org`.
- **Deployed Version Mismatch:** Production currently serves `9db2cfe` (`CitizenDashboard-BXUD_8Ml.js` with the TDZ bug), whereas the repaired bundle (`CitizenDashboard-*.js`) is built and verified locally awaiting authorized deployment.
