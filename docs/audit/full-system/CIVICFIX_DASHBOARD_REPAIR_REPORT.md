# CIVICFIX DASHBOARD CRASH — REPAIR REPORT

**Date:** 2026-12-08  
**Workspace:** `C:\Users\harsh\Downloads\stitch_civicfix_ai_platform_design`

## Repairs Implemented

1. **`src/pages/citizen/CitizenDashboard.jsx` (TDZ Crash + Null Safety + Scoped Boundaries):**
   - Moved `myComplaints` declaration before `activeMapSource` (eliminating the TDZ `ReferenceError`).
   - Guarded `complaints` and `mapComplaints` with `Array.isArray(...)`, null-safe string conversions (`String(c.title || '')`, `String(c.id || '')`), `item.createdAt ? ... : '—'`, and `hasValidCoordinates(...)`.
   - Wrapped the Registered Complaints list and Civic Issue Map sections in `<ErrorBoundary scoped ...>` so an isolated widget failure never crashes the entire dashboard.
   - Deduplicated mount `refreshComplaints()` if `AppContext` is already loading/loaded, and added `flex-wrap` to filter tabs.
2. **`src/context/AppContext.jsx` (Hydration, Retry & Unmount Resilience):**
   - Added `isMountedRef` and `complaintsInFlightRef` to prevent state updates after unmount and deduplicate concurrent `refreshComplaints()` calls.
   - Implemented bounded exponential backoff (`maxRetries = 2`, `300ms` / `600ms`) strictly for transient errors, while never retrying `400`/`401`/`403`/`404` and clearing stale session state on `401`.
   - Requested `{ size: 200 }` in `complaintService.getAll` to avoid backend `size=15` truncation.
3. **`src/components/common/ErrorBoundary.jsx` (Diagnostics & Reference ID):**
   - Generates a unique `CF-UI-*` Reference ID in `componentDidCatch` and displays `Reference ID: {refId}` in both scoped and full-page fallback UIs.
   - In development (`isDev`), displays `error.message` and `componentStack` while keeping raw stack traces hidden in production UI (`errorBoundary.test.js` preserved).
4. **`src/components/layout/CitizenLayout.jsx` & `src/components/common/TamilNaduOverviewMap.jsx` (Responsive Fixes):**
   - Adjusted header spacing (`px-3 sm:px-6`, `hidden xl:flex` desktop nav, compact CTA) so the user menu and buttons do not clip at `320–1024px`.
   - Constrained map overlay toolbar to `right-3 max-w-[calc(100%-1.5rem)]` (keeping `overflow-x-auto whitespace-nowrap`).
5. **`src/locales/en.json` & `src/locales/ta.json`:**
   - Added `citizenDashboard.untitledIssue` in English and Tamil.
