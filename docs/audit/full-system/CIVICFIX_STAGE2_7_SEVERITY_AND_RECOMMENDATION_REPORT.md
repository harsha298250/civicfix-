# CIVICFIX STAGE 2.7 — SEVERITY & RECOMMENDATION REPORT

**Date:** 2026-12-08  
**Workspace:** `C:\Users\harsh\Downloads\stitch_civicfix_ai_platform_design`

## 1. Rule-Based Severity Engine (`ai-service/app/severity.py`)
Confidence is **never** treated as severity. Severity (`LOW`, `MEDIUM`, `HIGH`, `CRITICAL`, `NEEDS_MANUAL_INSPECTION`) is derived transparently from defect category, frame coverage %, detection count, and optional calibrated area:
- **`open_manhole`:** `CRITICAL` (immediate pedestrian/traffic fall hazard).
- **`pothole`:** `HIGH` (`max_coverage >= 15%` or `area >= 2500 cm2` or `>= 4` detections), `MEDIUM` (`>= 4%` or `>= 600 cm2`), else `LOW`.
- **`waste_pile`:** `HIGH` (`>= 20%` or total `>= 30%`), `MEDIUM` (`>= 6%`), else `LOW`.
- **No detections:** `NEEDS_MANUAL_INSPECTION`.
Every response includes a human-readable `severity_explanation`.

## 2. Municipal Action Recommendations (`ai-service/app/recommendations.py`)
Provides category-specific municipal checklists for `pothole`, `open_manhole`, `waste_pile`, and `longitudinal_crack` / `transverse_crack` / `alligator_crack`, explicitly labeled:  
*"Note: Preliminary AI guidance only, not an automatic engineering decision."*

Verified in `ai-service/tests/test_ai_service.py` and backend `PotholeSeverityCalculatorTest` (`5/5` PASS).
