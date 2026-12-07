# CivicFix Stage 2.4 — Map Data Pipeline Report

**Status:** PASS (Local & Read-Only Prod) / BLOCKED (Local PostGIS)  
**Date:** 2026-12-07

## Problem & Root Cause
- Complaints with valid coordinates needed consistent coordinate resolution (`location.coordinates`, `coordinates`, `latitude`/`longitude`, GeoJSON `geometry.coordinates` `[lng, lat]`), status-based markers + legend, submission date, and role-authorized detail URLs without exposing citizen PII on public feeds.
- Browser Nominatim calls in `civicNavigation.js` and `geolocationService.js` bypassed backend rate limiting and failed CSP.

## Files Changed
- `backend/src/main/java/com/civicfix/gis/GisService.java`, `GisController.java` (`/api/gis/search?q=...`)
- `src/utils/civicNavigation.js`, `src/services/geolocationService.js`, `src/components/common/CivicNavigationPanel.jsx`
- `src/components/common/TamilNaduOverviewMap.jsx`, `src/pages/officer/CivicIssueMapPage.jsx`, `src/App.jsx`, `src/components/layout/AdminLayout.jsx`

## Tests & Verification
- Backend `Stage2SecurityAndFilterRegressionTest` (`4/4` PASS), Frontend `npm test` (`393/393` PASS).
- Live Render `GET /api/complaints/public/map`: `200 OK`, `7` sanitized records.
- Local PostgreSQL/PostGIS spatial query tests: **BLOCKED** locally (no PostgreSQL on `localhost:5432`).
