# CivicFix — Master GIS & Maps Report

**Date:** 2026-12-07

---

## 1. Location Autocomplete & Geocoding Compliance (ISSUE 04)
- **Root Cause:** `civicNavigation.js` (`searchNominatimPlaces`) and `geolocationService.js` (`reverseGeocode` fallback & `searchLocation`) issued direct browser `fetch` calls to `nominatim.openstreetmap.org`, violating CSP `connect-src` and Nominatim's `User-Agent` policy.
- **Repair:**
  - Backend `GisController.java` + `GisService.java`: Added `GET /api/gis/search?q=...` with `User-Agent`, `1 req/s` lock, backoff cooldown, LRU cache, and `2..120` char validation.
  - Frontend `civicNavigation.js` & `geolocationService.js`: Routed all forward search and reverse geocoding exclusively through `/api/gis/search` and `/api/gis/reverse-geocode` (zero direct browser Nominatim requests remain).
  - `CivicNavigationPanel.jsx`: Added `Retry` button (`setRetryNonce`) on lookup failure alongside `350ms` debounce, `AbortController`, keyboard `ArrowDown`/`ArrowUp`/`Enter`/`Escape`, and no-results state.

## 2. Complaint Maps & Markers (ISSUE 05 & ISSUE 08)
- **Repairs in `TamilNaduOverviewMap.jsx`:**
  - Added `resolveComplaintLatLng` (checks `location.coordinates`, `coordinates`, `latitude`/`longitude`, GeoJSON `geometry.coordinates` `[lng, lat]`) and `isComplaintMatch`.
  - Added shared `buildComplaintPopupElement` displaying reference ID (`#...`), priority pill, category, status, locality/address, and role-authorized `View Details` button.
- **Role Map Routing (`CivicIssueMapPage.jsx`, `App.jsx`, `AdminLayout.jsx`, `CitizenDashboard.jsx`):**
  - Added `/admin/map` route and sidebar link for `ADMIN`.
  - Fixed `SUPERVISOR` detail URL on `/supervisor/map` to `/supervisor/escalations`.
  - Added lazy-loaded `TamilNaduOverviewMap` section to `CitizenDashboard.jsx` backed by sanitized `complaintService.getPublicMapComplaints` with category, status, district filters, list/map sync, loading, empty, and retry states.
- **Live Public Map (`/map` on Render):** **PASS** — loaded OSM tiles (`200`), 15 Chennai GCC zone boundaries, and `7` sanitized public markers.
