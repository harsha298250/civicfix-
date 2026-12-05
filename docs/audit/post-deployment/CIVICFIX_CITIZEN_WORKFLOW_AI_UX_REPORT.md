# CivicFix — Citizen Complaint Workflow UX, AI Suggestion & Intelligence Report

**Date:** 2026-12-05  
**Base Published Commit:** `585aecd482aa44785af97d54ed71df18ed00ec8c`  
**Scope:** End-to-end inspection, UX/intelligence remediation, localization, and regression testing of the 4-step citizen complaint reporting workflow (`ReportComplaintPage.jsx` + supporting utilities/backend).

---

## Phase-by-Phase Status Summary

| Phase | Scope | Status | Notes |
| :--- | :--- | :--- | :--- |
| **Phase 1** | Inspect before editing | **PASS** | Traced full 4-step flow, `triageUtils.js`, `AiTriageService.java`, `DeterministicTriageEngine.java`, `defectMeasurement.js`, `ImageUploadManager.jsx`, `CreateComplaintRequest.java`, and `ComplaintService.java`. |
| **Phase 2** | Step 1: Incident Details & Suggestions | **PASS** | Added `analyzeComplaintText`, `isConfident` gating, matched keyword chips, `Apply Suggestion` / `Keep My Selection` / `Dismiss`, ambiguous & no-match (`"meow"`) handling, priority explanations, and `aria-pressed` category cards. |
| **Phase 3** | Step 2: Photographic Evidence | **PASS** | Removed stock Unsplash URL injection and demo sample attachment from real submission; added drag-and-drop and per-photo Replace action in `ImageUploadManager.jsx`. |
| **Phase 4** | Defect Measurement | **PASS** | Separated **A. Pixel Measurements** from **B. Physical Measurements**, added calibrated `cm/px` scale display, kept optional skip path, and added explicit `"not verified by municipal personnel"` disclaimer. |
| **Phase 5** | Step 3: GPS & Location | **PASS** | Preserved `null` coordinates when GPS is denied, added coordinate range validation (`[-90, 90]` / `[-180, 180]`), and removed duplicate `otherCategoryDescription` block from Step 3. |
| **Phase 6** | Step 4: Review & Submit | **PASS** | Added section `Edit` buttons, null-safe coordinate rendering, honest `"No photographs attached"` summary, and `submitInFlightRef` duplicate-submission guard. |
| **Phase 7** | AI & Recommendation Transparency | **PARTIAL** | Added live 6-capability status panel (`Available` vs `Disabled`) and advisory-only disclaimer. Gemini Computer Vision remains externally **BLOCKED** on Render (`AI_VISION_ENABLED=false`). |
| **Phase 8** | Tamil & English Localization | **PASS** | Replaced hardcoded JSX strings in `ReportComplaintPage.jsx` with `t('reportComplaint.*')` keys and added 83 matching English & Tamil keys in `en.json` and `ta.json`. |
| **Phase 9** | Responsive & Accessibility | **PARTIAL** | Added `aria-pressed`, `role="alert"`, responsive grids, and verified Vite production build (`3.85s`). Live 375px/430px browser visual inspection was not executed locally. |
| **Phase 10** | Testing & Evidence | **PASS** | Frontend `375/375` (`60` suites), Vite build succeeded, and `59/59` targeted non-Mockito backend tests passed. |

---

## 1. Original UX Problems & 2. Root Causes

1. **False/Unconfident Category Suggestions on Meaningless Text (`"meow"`):**
   - `AiTriageService.suggestCategory` returned `"ROADS"` with `50.0` confidence and `isConfident=false` as a fallback, and `ReportComplaintPage.jsx` ignored `res.isConfident` and mapped `res.category` directly.
   - `suggestCategoryFromText` returned only an ID string with no matched keywords, explanation, or ambiguity detection.
2. **Stock Photo Injection & Missing Upload Controls:**
   - `ReportComplaintPage.jsx` injected a hardcoded Unsplash URL (`https://images.unsplash.com/photo-1515162816999-a0c47dc192f7...`) whenever `formData.photos.length === 0` and mounted `allowSampleDemo={true}` on `ImageUploadManager`.
   - `ImageUploadManager.jsx` lacked drag-and-drop and per-photo replacement.
3. **Null Coordinates Crash & GPS Denial Block:**
   - `validateStep(3)` blocked submission when `coordinates` was `null`, and Step 4 unconditionally called `formData.coordinates.lat.toFixed(4)`, crashing if `coordinates` was `null` even though backend `CreateComplaintRequest` and `ComplaintService` allow `null` coordinates.
4. **Duplicate `others` Field in Step 3:**
   - `otherCategoryDescription` was rendered in both Step 1 and Step 3.
5. **Conflated Pixel vs Physical Measurements:**
   - Pixel inputs and physical reference inputs were not separated into distinct **Pixel** vs **Physical** sections, and calibrated scale (`cm/px`) was not surfaced alongside the `"not verified by municipal personnel"` notice.
6. **Hardcoded English Strings:**
   - Step 1–4 labels, measurement labels, GPS prompts, Step 4 review notices, and AI status labels contained hardcoded English strings in JSX.

---

## 3. Files Modified & Created

- `src/utils/triageUtils.js` — Added `analyzeComplaintText(text)` returning `{ categoryId, matchedKeywords, isConfident, alternatives, reasonCode }`.
- `backend/src/main/java/com/civicfix/ai/AiTriageService.java` — Enforced `isConfident` gating (`Category Lexicon Match:` check), extracted alternative categories, and returned `null` category/confidence when unconfident.
- `src/components/common/ImageUploadManager.jsx` — Added drag-and-drop (`onDragOver`/`onDragLeave`/`onDrop`) and per-photo Replace (`handleTriggerReplace`).
- `src/pages/citizen/ReportComplaintPage.jsx` — Upgraded Steps 1–4, recommendation panel, measurement separation, GPS/null-coordinate handling, duplicate-submit ref guard, Step 4 `Edit` buttons, and Phase 7 AI Transparency panel.
- `src/locales/en.json` & `src/locales/ta.json` — Added 83 bilingual `reportComplaint.*` keys.
- `tests/citizenWorkflowUx.test.js` — Added frontend regression tests for Phases 2–8 and 10.
- `backend/src/test/java/com/civicfix/ai/CitizenWorkflowSuggestionTest.java` — Added backend unit tests for `"meow"` (unconfident/null) vs pothole description (`ROADS`, confident).

---

## 4. Improvements Implemented

- **Step 1:** Consistent category cards with `aria-pressed` and selected checkmark; rich recommendation banner with matched keywords, backend heuristic score (when confident), `Apply Suggestion`, `Keep My Selection`, `Dismiss`, ambiguous multi-candidate selector, and calm `"No confident category recommendation"` notice for meaningless text; priority hints for P1–P4.
- **Step 2 & Measurement:** Removed stock Unsplash fallback and demo photo buttons; added drag-and-drop and Replace photo; separated **A. Pixel Measurements** and **B. Physical Measurements** with calibrated `cm/px` scale and non-verified disclaimer.
- **Step 3 & Step 4:** Preserved `null` coordinates when GPS is denied, validated coordinate ranges `[-90, 90]` / `[-180, 180]`, added section `Edit` buttons in Step 4, and guarded against duplicate submissions via `submitInFlightRef`.

---

## 5. AI Architecture & Actual Usage

| Capability | Implementation | Actual Runtime Status |
| :--- | :--- | :--- |
| Rule-based complaint triage | Deterministic keyword & hazard rules (`DeterministicTriageEngine.java`) | **Available** |
| Category suggestions | Client/server English & Tamil lexicon matching (`triageUtils.js`, `AiTriageService.java`) | **Available** |
| Priority recommendations | Deterministic hazard keyword scoring | **Available** |
| Spatial duplicate detection | PostGIS / Haversine radius query (`/api/complaints/public/nearby`) | **Available** |
| Multilingual text handling | English & Tamil lexicon + `en.json`/`ta.json` | **Available** |
| Optional Gemini computer vision | External Gemini API (`VisionTriageProperties.java`) | **Disabled / Unconfigured** on Render (`AI_VISION_ENABLED=false`) |

None of these capabilities can change complaint status, assign workers, or approve resolutions without authorized municipal staff.

---

## 6. Tamil Translation Coverage

- All 83 newly introduced `reportComplaint.*` UI strings across Steps 1–4, recommendation states, pixel/physical measurement labels, GPS/location fallbacks, review/edit controls, and the 6-item AI Transparency panel have complete Tamil translations in `src/locales/ta.json` verified by `tests/citizenWorkflowUx.test.js`.

---

## 7. Frontend & Backend Test Results

- **Frontend (`npm test`):** `375` passed, `0` failed, `0` skipped across `60` suites (`node --test`).
- **Frontend Production Build (`npm run build`):** Succeeded in `3.85s` (`dist/sw.js`, `121` precached entries).
- **Backend (`.\mvnw.cmd test` targeted non-Mockito suite):** `244` main and `141` test Java files compiled cleanly; `59` tests passed (`0` failures, `0` errors, `0` skipped) across `9` classes (`AdminControllerTest`, `CitizenWorkflowSuggestionTest`, `ClassificationAndTypoToleranceTest`, `DeterministicTriageEngineTest`, `CrossLingualDuplicateDetectionTest`, `DuplicateDetectionEngineTest`, `PriorityRecommendationAndSafetyTest`, `PromptRegistryTest`, `PostDeploymentRepairTest`).
- **Verification Scope Note:** Frontend tests use Node test mocks for browser/API adapters; backend `CitizenWorkflowSuggestionTest` exercises the real `AiTriageService` + `DeterministicTriageEngine` Java classes without external HTTP/DB. Full Mockito/Testcontainers suites (`AdminServiceTest`) were not run in the local Java 21 sandbox and should execute in GitHub Actions CI.

---

## 8. Responsive Browser Verification, 9. External Config & 10. Remaining Limitations

- **Responsive Verification:** Verified responsive Tailwind grid classes (`grid-cols-2 sm:grid-cols-3`, `grid-cols-1 sm:grid-cols-2`, `lg:col-span-12`) and build output; live headless browser screenshots at 375px/430px against the updated local UI were not captured in this pass (**PARTIAL**).
- **Remaining External Configuration:** Render backend requires `AI_VISION_ENABLED=true`, `AI_VISION_PROVIDER=gemini`, and `GOOGLE_AI_API_KEY` if Gemini photo analysis is to be enabled.
- **Remaining Limitations:** Single-photo defect measurement remains an unverified planar approximation requiring a coplanar reference marker; `ImageUploadManager.jsx` still contains a few internal camera modal strings in English when webcam hardware is invoked.
