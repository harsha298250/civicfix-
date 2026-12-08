# CIVICFIX STAGE 2.7 — INITIAL SYSTEM, MOBILE UI/UX & AI AUDIT

**Date:** 2026-12-08  
**Workspace:** `C:\Users\harsh\Downloads\stitch_civicfix_ai_platform_design`

---

## 1. Mobile UI/UX Findings
1. **Report Defect Stepper (`src/pages/citizen/ReportComplaintPage.jsx:583-630`):**
   - On `< sm` viewports (`320–430px`), step labels (`<div className="min-w-0 hidden sm:block">`) are hidden, leaving only `1, 2, 3, 4` circles without visible step names.
   - Step labels must clearly show `1. Incident Details`, `2. Location`, `3. Evidence & AI Analysis`, `4. Review & Submit` on both mobile and desktop (with a compact active-step banner on mobile + accessible step pills) without overlapping or dropping uploaded photos.
2. **Public Issues List & Mobile Layout (`PublicMapPage.jsx`, `CitizenIssueMapPage.jsx`):**
   - `PublicMapPage.jsx` places the Public Issues List in a 4-column sidebar (`lg:col-span-4`) and lacks an explicit mobile List/Map toggle, forcing mobile users to scroll past the entire list to see the map.
   - Cards lack structured `PUBLIC COMPLAINT` visual hierarchy, AI assessment badge (when available), and full-width mobile tap targets.
3. **Responsive Map Controls (`TamilNaduOverviewMap.jsx`):**
   - The overlay toolbar (`Boundaries`, `TN State`, `GCC Zones`, `Clusters`, `Heatmap`, `Jump to District`, `Fit TN`) is crowded on `320–430px` screens; needs a compact collapsible Map Settings panel on mobile while keeping desktop toolbar compact and zoom/attribution visible.

## 2. Public Community Map Findings
- **Resolved in Workspace (Stage 2.7 Part A):** `ComplaintService.getPublicMapComplaints`, `ComplaintRepository.findAllForPublicMap`, `PublicMapComplaintResponse`, and `CitizenIssueMapPage` (`useState('PUBLIC')`) now expose all citizens' eligible complaints with civic coordinates (`locationUnavailable` when missing) while strictly excluding all reporter PII.

## 3. AI Road Damage Model Selection Audit
Inspected Hugging Face candidates via `HfApi`:
- `cvtechniques/road-damage-detection-yolov11` (`cc-by-4.0`): contains only `README.md`, `Picture1.jpg`, `results.png`, `val_batch0_pred.jpg` — **no downloadable `.pt` or `.onnx` weights**.
- **`Ank0805/waste-pothole-manhole-detection` (`mit`):** contains **`waste , pothole and open manhole detection.pt`** (Ultralytics YOLO11n, `640×640`, ~2.59M params) supporting `pothole`, `open_manhole`, and `waste_pile`.
- **Selected Model:** `Ank0805/waste-pothole-manhole-detection` for real local FastAPI inference (`ai-service/`), with crack classes explicitly reported as unsupported by this checkpoint rather than fabricated.
