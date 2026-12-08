# CivicFix Stage 2.7 — Performance & Lighthouse Audit Report

**Date:** 2026-12-08  
**Scope:** Vite Production Bundle, Local `vite preview` Lighthouse (`http://127.0.0.1:4173/`), and Live Production Baseline (`194fd8b`)  

---

## 1. Executive Summary

Stage 2.7 preserves the Stage 2.6 bundle optimization and lazy-loading architecture while adding mobile-first UI upgrades (`ReportComplaintPage`, `CitizenLayout`, `PublicMapPage`, `CitizenIssueMapPage`, `TamilNaduOverviewMap`).

- **Production Vite Build (`task-9944`):** Succeeded in `9.07 s` with PWA precache `134` entries (`2266.76 KiB`).
- **Local Stage 2.7 Desktop (`vite preview`):** Performance **`100`**, Accessibility **`96`**, Best Practices **`96`**, SEO **`100`** (`LCP 0.6 s`, `TBT 0 ms`, `CLS 0.002`).
- **Local Stage 2.7 Mobile (`vite preview`):** Performance **`77`**, Accessibility **`96`**, Best Practices **`96`**, SEO **`100`** (`TBT 10 ms`, `CLS 0`, `LCP 4.2 s` with `560 ms` local preview root-document latency).

---

## 2. Lighthouse Comparison

### A. Stage 2.7 Local Build (`http://127.0.0.1:4173/`, single run each)

| Metric | Mobile | Desktop |
|---|---|---|
| **Performance** | `77` | `100` |
| **Accessibility** | `96` | `96` |
| **Best Practices** | `96` | `96` |
| **SEO** | `100` | `100` |
| **FCP** | `4.2 s` | `0.3 s` |
| **LCP** | `4.2 s` | `0.6 s` |
| **TBT** | `10 ms` | `0 ms` |
| **CLS** | `0` | `0.002` |
| **Speed Index** | `3.1 s` | `0.4 s` |

> **Note:** On local `vite preview`, the only flagged opportunity on Mobile was `server-response-time` (`Root document took 560 ms`), which reflects local Node preview serving rather than Render CDN static delivery.

### B. Pre-Stage 2.7 Live Production Baseline (`194fd8b` on Render)

- **Mobile (3-run median):** Performance `69` (`60, 80, 69`), LCP `2.4 s`, Accessibility `100`, Best Practices `92`, SEO `100`, Transfer `479 KiB`.
- **Desktop (3-run median):** Performance `87` (`88, 79, 87`), LCP `1.0 s`, Accessibility `100`, Best Practices `92`, SEO `100`.

---

## 3. Performance Engineering Highlights

- **Zero Layout Shift (`CLS 0` mobile / `0.002` desktop):** Explicit mobile stepper dimensions, responsive header breakpoints in `CitizenLayout.jsx`, and full-width mobile list cards prevent reflow jumps.
- **Minimal Main-Thread Blocking (`TBT 10 ms` mobile / `0 ms` desktop):** Leaflet map views and routes remain code-split; on mobile `/map` and `/citizen/map`, users default to the lightweight `Issues List` view and load `Map View` on toggle without unnecessary work on hidden `0×0` containers.
