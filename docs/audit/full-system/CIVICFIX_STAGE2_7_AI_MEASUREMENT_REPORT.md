# CIVICFIX STAGE 2.7 — AI MEASUREMENT REPORT

**Date:** 2026-12-08  
**Workspace:** `C:\Users\harsh\Downloads\stitch_civicfix_ai_platform_design`

## 1. Pixel-Space Bounding-Box Measurements (`ai-service/app/measurement.py`)
For every detection, the service returns:
- `detection_id`, `category`, `confidence`
- `bounding_box`: `{ xmin, ymin, xmax, ymax }`
- `pixel_width`, `pixel_height`, `pixel_area` (`px_w * px_h`)
- `image_area_percent`: `(pixel_area / (img_width * img_height)) * 100`
- `measurement_type`: `"BOUNDING_BOX_ESTIMATE"` (`segmentation_area: null` because `yolo11n` checkpoint outputs bounding boxes rather than polygon masks)

## 2. Calibrated vs. Uncalibrated Physical Measurements
- **Uncalibrated (Default):** Never fabricates centimetres or depth. Sets `calibrated: false` and returns exact message:  
  `"Physical dimensions cannot be reliably determined from this image. On-site measurement is required."`
- **Calibrated (`pixels_per_cm > 0` + `calibration_method`):** Computes planar `length_cm`, `width_cm`, `visible_area_cm2`, `calibration_method`, `scale_pixels_per_cm`, `units: "cm / cm2"`, and `uncertainty: "±15% planar bounding-box estimate (depth not measured from single 2D image)"`.
- Verified in `ai-service/tests/test_ai_service.py::test_calibration_and_severity_rules` and backend `PotholeMeasurementEngineTest` (`4/4` PASS).
