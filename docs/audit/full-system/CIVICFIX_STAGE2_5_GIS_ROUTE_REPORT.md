# CivicFix Stage 2.5 — GIS Search & Route Planner Report

**Date:** 2026-12-07

## Changes Implemented
- **Backend Proxy (`GisService.java`, `GisController.java`):** `GET /api/gis/search?q=...` with Nominatim `User-Agent`, `1 req/s` rate lock, backoff cooldown, LRU cache (`1000` entries), and `2..120` character validation.
- **Frontend (`civicNavigation.js`, `geolocationService.js`):** Routed all forward search and reverse geocoding through `/api/gis/search` and `/api/gis/reverse-geocode` (zero direct browser Nominatim calls).
- **Modern Route Planner (`CivicNavigationPanel.jsx`):** Added **Swap start and destination** button (`swap_horiz`), GPS start button, debounced autocomplete with keyboard navigation & `Retry` button, clear buttons, OSRM route geometry/distance/duration display, and error states.

## Verification
- Backend `Stage2SecurityAndFilterRegressionTest` (`5/5` PASS), Frontend `npm test` (PASS). Live Nominatim/OSRM execution of Chennai Central → T. Nagar / T. Nagar → Anna Nagar / Adyar → Velachery requires deployed backend `/api/gis/search` and is **NOT TESTED** live until deploy.
