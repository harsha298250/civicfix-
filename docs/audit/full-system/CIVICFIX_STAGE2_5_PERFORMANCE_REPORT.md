# CivicFix Stage 2.5 — Performance & PageSpeed Report

**Date:** 2026-12-07

## 1. Performance & Responsiveness Repairs
- Localized hero WebP (`/hero-city.webp`, `/hero-city-480.webp`) with `fetchpriority="high"` preload in `index.html`; added `public/robots.txt` & canonical tag.
- Split `leaflet.css` out of `src/index.css`; lazy-loaded authenticated layouts and `firebaseAuth.js`; set `font-display: block` + `1em` box on `.material-symbols-outlined`; floated `serverUnreachable` alert (`fixed bottom-4`).
- Fixed `320px` login utility bar wrapping (`LoginPage.jsx`) and `768px` header hamburger clipping (`PublicLayout.jsx`).
- **ARD Manifest (`/.well-known/ard.json`):** Documented that CivicFix does not support ARD; `render.yaml` `/* -> /index.html` SPA rewrite returns HTML for unknown `.well-known` paths.

## 2. Measured Lighthouse Results (3x Local Preview Medians vs Pre-Deploy Prod)
- **Local Desktop:** Performance `88` (`88, 89, 88`), FCP `0.3s`, LCP `2.2s`, TBT `60ms`, CLS `0.002`, Accessibility `96`, Best Practices `96`, SEO `100`.
- **Local Mobile:** Performance `59` (`74, 58, 59` vs `42` prod), FCP `1.0s`, CLS `0` (`0, 0, 0` vs `0.161` prod), Speed Index `1.5s` (vs `5.0s` prod), LCP `13.1s` (`3.6s, 13.1s, 13.3s`).
- Live deployed PageSpeed comparison on `https://civicfix-frontend-qkgw.onrender.com/` requires deploying these local changes first.
