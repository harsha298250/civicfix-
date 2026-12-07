# CivicFix Stage 2.5 — Citizen Map Report

**Date:** 2026-12-07

## Changes Implemented
- **`CitizenLayout.jsx` (`en.json`, `ta.json`):** Added **"My Civic Map"** (`nav.myCivicMap`) linking directly to `/citizen/map`.
- **`CitizenDashboard.jsx`:** Integrated lazy-loaded `TamilNaduOverviewMap` with **"My Complaints / Community Feed"** toggle (`mapScope`), category/status/district filters, `"Map location unavailable"` badge when coordinates are missing, list/map selection sync, and `/citizen/complaints/:id` detail navigation.
- **`CitizenIssueMapPage.jsx`:** Added `CivicNavigationPanel` OSRM Route Planner toggle (`showRoutePlanner`, `routeGeometry`).
- **`TamilNaduOverviewMap.jsx`:** Status-based marker colors/icons, readable status legend, submission date in popups, `resolveComplaintLatLng` coordinate fallbacks, and strict privacy isolation.

## Verification
- `npm test` (`394/394` PASS), `npm run build` (PASS). Live authenticated citizen E2E remains pending staging deployment.
