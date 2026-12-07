# CivicFix Stage 2.4 — Initial Audit Report

**Status:** PASS  
**Date:** 2026-12-07  
**Workspace:** `C:\Users\harsh\Downloads\stitch_civicfix_ai_platform_design` (`main` @ `470d3b8a1b98ac7b01516eec4cb3d7ac93ae462e` + local repairs)

## Problem Identified & Root Causes
1. **Map Data & Popups:** `TamilNaduOverviewMap.jsx` lacked status-based marker styling/legend, submission date, full coordinate fallbacks, and role-aware detail links; `CitizenDashboard.jsx` only showed the public feed instead of toggling between the citizen's personal complaints and the community feed; `CitizenIssueMapPage.jsx` lacked the OSRM route planner.
2. **Location Search:** `civicNavigation.js` and `geolocationService.js` called `nominatim.openstreetmap.org` directly from the browser, conflicting with CSP and Nominatim `User-Agent` rules.
3. **Google Sign-In:** Render CSP (`render.yaml`, `SecurityConfig.java`) blocked `https://apis.google.com/js/api.js` and omitted `frame-src` (`firebaseapp.com`, `accounts.google.com`).
4. **Performance & CLS:** External Unsplash hero image, global `leaflet.css`, eager `firebaseAuth` loading, icon font-display swap, and sticky offline banner caused slow Mobile LCP and CLS `0.234–0.283`.
5. **ARD Manifest:** `/.well-known/ard.json` hits `render.yaml` SPA fallback (`/* -> /index.html`); CivicFix does not support ARD.

## Files Inspected
`src/App.jsx`, `src/context/AppContext.jsx`, `src/components/common/TamilNaduOverviewMap.jsx`, `src/pages/citizen/CitizenDashboard.jsx`, `src/pages/citizen/CitizenIssueMapPage.jsx`, `src/services/geolocationService.js`, `src/utils/civicNavigation.js`, `src/services/firebaseAuth.js`, `render.yaml`, `backend/src/main/java/com/civicfix/config/SecurityConfig.java`, `backend/src/main/java/com/civicfix/gis/GisController.java`, `GisService.java`, `CivicLexicon.java`, `PotholeDetectionService.java`.
