# CIVICFIX STAGE 2.6 — CITIZEN DASHBOARD REPAIR REPORT

**Date:** 2026-12-08  
**Workspace:** `C:\Users\harsh\Downloads\stitch_civicfix_ai_platform_design`

## 1. Permanent TDZ & Dashboard Repairs Implemented
1. **`src/pages/citizen/CitizenDashboard.jsx`:**
   - Moved `const myComplaints = ...` declaration **before** `const activeMapSource = mapScope === 'MY' ? myComplaints : mapComplaints;` so `myComplaints` is always initialized before `activeMapSource` and `filteredMapComplaints` evaluate.
   - Added null/array guards (`safeComplaints`, `safeMapComplaints`, `String(c.title || '')`, `String(c.id || '')`, `item.createdAt ? ... : '—'`, `hasValidCoordinates(...)`).
   - Wrapped the Registered Complaints list and Civic Issue Map sections in `<ErrorBoundary scoped ...>` so an error in an optional widget cannot crash the entire dashboard.
   - Deduplicated mount `refreshComplaints()` when `AppContext` is already loading/loaded, and added `flex-wrap` to complaint filter tabs.
2. **`src/context/AppContext.jsx`:**
   - Added `isMountedRef` and `complaintsInFlightRef` deduplication, bounded transient retries (`maxRetries = 2`), immediate non-retry handling on `400`/`401`/`403`/`404` (clearing stale session on `401`), and `{ size: 200 }` pagination.
3. **`src/components/common/ErrorBoundary.jsx`:**
   - Added `CF-UI-*` Reference IDs for production and retained `error.message` + `componentStack` diagnostics in development (`isDev`).
4. **`src/components/layout/CitizenLayout.jsx` & `src/components/common/TamilNaduOverviewMap.jsx`:**
   - Resolved mobile/tablet (`320–1024px`) header and map toolbar clipping.

## 2. Separately Tracked Stage 2.6 Issues (Phase 6)
- **Map Visibility (`CitizenIssueMapPage.jsx`, `complaintService.js`, `CivicNavigationPanel.jsx`):** Added `MY` personal complaints scope vs `PUBLIC` `k=5` privacy-suppressed feed, `{ size: 200 }` citizen fetch, and `durationMin` route fix.
- **Google Auth / Firebase (`apiClient.js`, `firebaseConfig.js`):** Decoupled static Firebase import from `apiClient.js` so `/` and `/map` do not eagerly initialize Firebase.
- **Lighthouse Performance (`public/fonts/kJEhBvYX7BgnkSrUwT8OhrdQw4oELdPIeeII9v6oFsI.woff2`, `App.jsx`, `vite.config.js`, `render.yaml`):** Subsetted 4.0 MB icon font to `17.9 KiB`, made `LandingPage` eager, excluded `vendor-firebase`/`vendor-leaflet` from `modulePreload`, and added static `Cache-Control` rules.
- **Invalid ARD Manifest (`public/.well-known/ard.json`):** Added valid ARD JSON manifest (`ard-schema` score `0` -> `0.9`).
