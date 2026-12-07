# CivicFix Stage 2.5 — Defect Register

| ID | Area | Defect | Resolution | Status |
| :--- | :--- | :--- | :--- | :--- |
| **S2.5-01** | Google Auth | Unregistered Google accounts could auto-provision a Citizen user | Enforced `isGoogleProvider()` / `loginOnly` rejection (`401`) + `firebaseSignOut(auth)` | **Fixed locally** |
| **S2.5-02** | Google Auth | Render CSP blocked `apis.google.com/js/api.js` & `frame-src` | Updated CSP in `render.yaml` & `SecurityConfig.java` | **Fixed locally** (needs Render deploy) |
| **S2.5-03** | Registration | `RegisterPage.jsx` exposed Google Sign-In | Removed Google button, divider, GSI script & redirect handler | **Fixed locally** |
| **S2.5-04** | Citizen Map | `CitizenLayout.jsx` lacked `"My Civic Map"` link; `CitizenDashboard` lacked personal/public toggle; `CitizenIssueMapPage` lacked OSRM planner | Added `nav.myCivicMap` (`/citizen/map`), `"My Complaints / Community Feed"` toggle, missing-coord badge, status markers/legend, & OSRM planner | **Fixed locally** |
| **S2.5-05** | Route Planner | Direct browser Nominatim calls in `civicNavigation.js` & `geolocationService.js`; missing Swap button | Routed via `/api/gis/search` & `/api/gis/reverse-geocode`; added Swap & Retry controls | **Fixed locally** |
| **S2.5-06** | Worker Sidebar | Over-restrictive task filter & missing active task persistence | Fixed `ROLE_WORKER` filter & `sessionStorage` `:taskId` persistence | **Fixed locally** |
| **S2.5-07** | Performance / Mobile | External Unsplash hero, `leaflet.css`, eager Firebase, font/banner CLS, `320px`/`768px` clipping | Local WebP preload, code-splitting, `fixed` offline banner, `PublicLayout`/`LoginPage` responsive fixes | **Fixed locally** |
