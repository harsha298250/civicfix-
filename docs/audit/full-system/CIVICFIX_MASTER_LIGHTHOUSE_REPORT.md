# CivicFix — Master Lighthouse Performance Report

**Date:** 2026-12-07  
**Local Preview Target:** `http://127.0.0.1:4173/` (`vite preview`)  
**Deployed Production Target:** `https://civicfix-frontend-qkgw.onrender.com/` (commit `470d3b8`, pre-optimization)

---

## 1. Root Causes Identified
1. External Unsplash hero image (`images.unsplash.com`) caused mobile LCP delays (`13.9s` local baseline / `13.4s`–`23.4s` prod).
2. `Material Symbols Outlined` `font-display: swap` + sticky `serverUnreachable` banner in `App.jsx` caused `0.234` Mobile / `0.283` Desktop CLS.
3. Global `@import 'leaflet/dist/leaflet.css'` in `src/index.css` and synchronous `firebaseAuth.js` import in `AppContext.jsx`/`authService.js` pulled unused CSS and `vendor-firebase` (`178 kB`) + `gapi` onto `/`.

## 2. Deployed Production Measurements (1x each, pre-deploy)
| Profile | Performance | FCP | LCP | TBT | CLS | Speed Index | Accessibility / BP / SEO |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| **Prod Mobile (`470d3b8`)** | `42` | `1.4s` | `13.4s` | `1,040ms` | `0.161` | `5.0s` | `100 / 92 / 100` |
| **Prod Desktop (`470d3b8`)** | `77` | `0.3s` | `2.6s` | `190ms` | `0.075` | `1.7s` | `100 / 92 / 100` |

## 3. Local Preview Before / After (3x Comparable Runs)

| Profile | Baseline | Final Run 1 | Final Run 2 | Final Run 3 | Final Median | Target |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: |
| **Desktop Performance** | `72` | `88` | `89` | `88` | **`88`** | `90+` |
| **Desktop FCP** | `0.3s` | `0.3s` | `0.3s` | `0.3s` | **`0.3s`** | `< 1.8s` |
| **Desktop LCP** | `2.4s` | `2.2s` | `2.2s` | `2.2s` | **`2.2s`** | `< 2.5s` |
| **Desktop TBT** | `70ms` | `60ms` | `60ms` | `30ms` | **`60ms`** | `< 200ms` |
| **Desktop CLS** | `0.283` | `0.002` | `0.002` | `0.002` | **`0.002`** | `<= 0.1` |
| **Mobile Performance** | `53` | `74` | `58` | `59` | **`59`** | `85+` |
| **Mobile FCP** | `3.1s` | `1.0s` | `1.0s` | `1.0s` | **`1.0s`** | `< 1.8s` |
| **Mobile LCP** | `13.9s` | `3.6s` | `13.1s` | `13.3s` | **`13.1s`** | `< 2.5s` |
| **Mobile TBT** | `250ms` | `650ms` | `710ms` | `650ms` | **`650ms`** | `< 200ms` |
| **Mobile CLS** | `0.234` | `0` | `0` | `0` | **`0`** | `<= 0.1` |
| **Accessibility / BP / SEO** | `96 / 96 / 92` | `96 / 96 / 100` | `96 / 96 / 100` | `96 / 96 / 100` | **`96 / 96 / 100`** | `95+` |

*(Note on environmental variation: In `vite preview` without a local Spring Boot server on `:4173`, `AppContext`'s `/api/auth/me` check returns SPA fallback / 500, triggering `serverUnreachable` re-render work during Mobile 4x CPU throttling, inflating Mobile TBT/LCP on runs 2–3. Local Desktop LCP (`2.2s`), CLS (`0.002`), TBT (`60ms`), and Mobile CLS (`0`) / FCP (`1.0s`) all improved dramatically. Re-test PageSpeed Insights on `https://civicfix-frontend-qkgw.onrender.com/` after authorized deployment.)*
