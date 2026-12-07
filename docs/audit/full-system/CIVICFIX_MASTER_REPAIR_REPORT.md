# CivicFix — Master Repair Report (Phase D)

**Date:** 2026-12-07

---

## Summary of Local Code Repairs Implemented

| Area | Files Modified | Repair Summary | Verification |
| :--- | :--- | :--- | :--- |
| **Lighthouse LCP / CLS / SEO** | `index.html`, `public/hero-city*.webp`, `public/fonts/fonts.css`, `public/robots.txt`, `src/index.css`, `src/App.jsx`, `src/context/AppContext.jsx`, `src/services/authService.js`, `src/pages/public/LandingPage.jsx`, map components | Local WebP hero preload; moved `leaflet.css` to map chunks; lazy-loaded authenticated layouts & `firebaseAuth.js`; `font-display: block` + `1em` box on icons; `fixed bottom-4` offline banner; `robots.txt` & canonical link. | `npm test` (`393/393`), `npm run build` (`10.95s`), Lighthouse runs |
| **Google Sign-In CSP** | `render.yaml`, `SecurityConfig.java` | Added `https://apis.google.com` (`script-src`), `firebaseapp.com` + `accounts.google.com` (`frame-src`), and `www.googleapis.com` + `apis.google.com` (`connect-src`). | Pending Render deploy for live verification |
| **Location Autocomplete** | `GisService.java`, `GisController.java`, `civicNavigation.js`, `CivicNavigationPanel.jsx`, `geolocationService.js` | Added `/api/gis/search?q=...` proxy with `User-Agent`, `1 req/s` lock, cooldown & LRU cache; routed `civicNavigation.js` & `geolocationService.js` through backend GIS proxy; added `Retry` button. | Backend unit (`47/47`), `npm test` (`393/393`) |
| **Complaint Map Popups & Routes** | `TamilNaduOverviewMap.jsx`, `CivicIssueMapPage.jsx`, `App.jsx`, `AdminLayout.jsx` | Added `resolveComplaintLatLng`, `isComplaintMatch`, `buildComplaintPopupElement` (ref ID, priority, status, locality, role-aware `View Details`); added `/admin/map`; fixed Supervisor detail link. | `npm test` (`393/393`), `npm run build` |
| **Password Reset** | `firebaseAuth.js`, `ForgotPasswordPage.jsx`, `ResetPasswordPage.jsx`, `en.json`, `ta.json` | Added `60s` resend cooldown (`auth.resendResetLink`), `verifyPasswordResetCodeToken` pre-check, `autoComplete="new-password"`. | `npm test` (`393/393`) |
| **Citizen Dashboard Map** | `CitizenDashboard.jsx` | Added lazy-loaded `TamilNaduOverviewMap` section with sanitized public feed, filters, list/map sync, loading, empty, and retry states. | `npm test` (`393/393`), `npm run build` |
| **Field Worker Sidebar** | `WorkerLayout.jsx` | Enabled task actions for `ROLE_WORKER` tasks, persisted active `:taskId` in `sessionStorage`, added `"No assigned task yet"` hint. | `npm test` (`393/393`) |
| **Mobile Header Overflow** | `PublicLayout.jsx` | Added `max-w-full overflow-x-clip` & `min-w-0` on header bar. | `npm run build`, 9-viewport browser check |
