# CivicFix Stage 2.8 — Smart Vision & Defect Intelligence Upgrade Report

**Date:** 2026-12-08  
**Workspace:** `C:\Users\harsh\Downloads\stitch_civicfix_ai_platform_design`  
**Status:** Local Implementation & Verification Complete (No Git Commit/Push or Render Deployment Executed)

---

## 1. Root-Cause Findings from Stage 2.7 Inspection

1. **False Defect & Reference Marker Detection (`src/utils/defectMeasurement.js` & `ReportComplaintPage.jsx`):**
   - `analyzeDefectImagePixels` previously accepted any dark pixel region up to `65%` of the frame as a defect and any bright neutral pixels up to `35%` as an `A4_SHEET` marker without checking rectangularity, fill ratio, or image-edge spanning.
   - `ReportComplaintPage.jsx` defaulted `markerType` from `'NONE'` to `'A4_SHEET'`, inventing physical `cm` values when no reference marker was selected.
2. **Missing Image-Quality & Threshold Separation (`ai-service/app/`):**
   - Lacked deterministic blur/darkness/overexposure/tiny-image checks, normalized coordinates (`[0..1]`), and explicit `CONFIRMED` vs `LOW_CONFIDENCE` vs `UNSUITABLE_IMAGE` vs `NO_ISSUE_DETECTED` statuses.
3. **Lack of Pre-Submission Dual-Model Fusion & Explicit Consent (`backend` + `ReportComplaintPage.jsx`):**
   - Only a generic external consent checkbox existed without distinguishing **Local CivicFix YOLO11n** from **Optional External Google Gemini Vision**, and without surfacing model disagreements or partial-analysis fallbacks.

---

## 2. Files Modified & Created

### Python AI Service (`ai-service/`)
- [schemas.py](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/ai-service/app/schemas.py): Added `NormalizedBox`, `detection_status`, `model_id`, `measurement_label`, `image_quality`, `quality_warnings`, `analysis_status`, and `low_confidence_detections`.
- [image_processing.py](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/ai-service/app/image_processing.py): Added `MIN_IMAGE_WIDTH`/`MIN_IMAGE_HEIGHT` (`120px`) validation and `assess_image_quality` (`GOOD`, `DARK`, `OVEREXPOSED`, `BLURRY`, `POOR`).
- [measurement.py](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/ai-service/app/measurement.py): Added `measurement_label` (`"Pixel estimate"`, `"Calibrated estimate"`) and scale bounds (`1.0 <= pixels_per_cm <= 500.0`) rejection.
- [inference.py](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/ai-service/app/inference.py) & [severity.py](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/ai-service/app/severity.py): Separates `CONFIRMED` (`>= CONFIDENCE_THRESHOLD`) from `LOW_CONFIDENCE`, downgrades `POOR` quality images to `UNSUITABLE_IMAGE`, and computes normalized `[0..1]` boxes.
- [test_ai_service.py](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/ai-service/tests/test_ai_service.py): Expanded to `6` tests covering real YOLO11n inference, dark/blurry quality warnings, small/corrupt/oversized rejection, and invalid scale bounds.

### Spring Boot Backend (`backend/`)
- [GeminiGeneralVisionService.java](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/backend/src/main/java/com/civicfix/ai/vision/GeminiGeneralVisionService.java): Structured Gemini scene understanding (`sceneDescription`, `visibleObjects`, `possibleCivicIssue`, `suggestedCategory`, `supportingObservations`, `confidence`, `uncertaintyNote`, `imageQuality`, `relevantToCivicComplaint`, `humanConfirmationRequired`), strictly gated by `externalConsent == true` and EXIF-stripped via `ImagePrivacyPreprocessor`.
- [SmartVisionAnalysisResponse.java](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/backend/src/main/java/com/civicfix/ai/vision/SmartVisionAnalysisResponse.java): Separates `localAiAnalysis`, `externalVisionAnalysis`, `textTriage`, and `fusion`.
- [SmartVisionOrchestrator.java](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/backend/src/main/java/com/civicfix/ai/vision/SmartVisionOrchestrator.java): Combines Local YOLO11n, Optional Gemini Vision, and `DeterministicTriageEngine`, surfacing `DISAGREEMENT`, `COMPLEMENTARY_GENERAL_VISION`, `PARTIAL_LOCAL_ONLY`, `NO_ISSUE_DETECTED`, `UNSUITABLE_IMAGE`, and `AI_UNAVAILABLE` without silent overrides.
- [SmartVisionController.java](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/backend/src/main/java/com/civicfix/ai/vision/SmartVisionController.java): Exposes authenticated `POST /api/ai/vision/analyze` (`multipart/form-data`, max `10 MB`, `JPEG`/`PNG`/`WEBP`).
- [SmartVisionOrchestratorTest.java](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/backend/src/test/java/com/civicfix/ai/vision/SmartVisionOrchestratorTest.java): `4` unit tests verifying consent gating, model disagreement, Gemini timeout fallback, and submission availability when AI is unavailable.

### React Frontend (`src/` & `tests/`)
- [defectMeasurement.js](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/src/utils/defectMeasurement.js): Separates `'Pixel estimate'`, `'Calibrated estimate'`, and `'Not measurable'`; removes silent `A4_SHEET` fallback; enforces marker fill-ratio (`>= 0.55`), image-edge guards, and `<= 45%` defect box area limits.
- [complaintService.js](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/src/services/complaintService.js): Added `analyzeSmartVision(...)`.
- [SmartVisionPanel.jsx](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/src/components/citizen/SmartVisionPanel.jsx) & [ReportComplaintPage.jsx](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/src/pages/citizen/ReportComplaintPage.jsx): Clean responsive Smart Vision card with explicit Local vs Optional External consent, SVG region overlay, quality warnings, model disagreement banner, and Confirm / Change category / Edit description / Retry / Remove controls.
- [en.json](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/src/locales/en.json) & [ta.json](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/src/locales/ta.json): Added full English & Tamil translations for all Smart Vision keys.
- [stage28SmartVisionAndMeasurement.test.js](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/tests/stage28SmartVisionAndMeasurement.test.js): `6` regression tests for measurement guards and Smart Vision UI separation.

---

## 3. Model Capabilities, Limitations & Honesty Disclosures

- **YOLO11n (`Ank0805/waste-pothole-manhole-detection`):** Supports ONLY `waste_pile`, `pothole`, and `open_manhole`. Does not support road crack subclasses (`longitudinal_crack`, `transverse_crack`, `alligator_crack`).
- **External Gemini Vision:** Tested via mocked `HttpClient` responses in `SmartVisionOrchestratorTest`; live external Gemini API calls were **NOT** executed in this local pass (requires live `GOOGLE_AI_API_KEY` + `AI_VISION_ENABLED=true`).
- **Physical Measurements:** Single-image depth is **never** estimated. Calibrated planar `cm` estimates were validated on synthetic pixel buffers (`stage28SmartVisionAndMeasurement.test.js` and `productionAuditFixes.test.js`), not on field-measured physical photographs.

---

## 4. Verification Results

| Check | Command / Tool | Result | Notes |
|---|---|---|---|
| **Python AI Service** | `python -m pytest -v tests/test_ai_service.py` | **PASS (`6/6`)** | `32.58 s`; real YOLO11n model loaded & tested |
| **Backend Targeted Suites** | `.\mvnw.cmd -B test -Dtest=SmartVisionOrchestratorTest,...` | **PASS (`40/40`)** | `01:17 min`, `BUILD SUCCESS`; full PostgreSQL `@SpringBootTest` suite requires CI/PostGIS |
| **Frontend Test Suite** | `npm test` | **PASS (`417/417`)** | `67` suites, `0` failed, `0` skipped |
| **Frontend Production Build** | `npm run build` | **PASS (`26.47 s`)** | PWA `134` entries (`2280.68 KiB`) |
| **Responsive Browser Check** | `http://127.0.0.1:4176` (`320×568`, `360×800`, `390×844`, `412×915`, `430×932`, `1280×800`) | **PASS** | Zero React crashes, zero `Invalid LatLng`, zero horizontal overflow on `/` and `/map`; `/citizen/complaints/new` cleanly redirected to `/login` |
