import { test, describe } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';

import { analyzeComplaintText, suggestCategoryFromText } from '../src/utils/triageUtils.js';
import { computeCalibratedMeasurement } from '../src/utils/defectMeasurement.js';

const ROOT = process.cwd();
const readSrc = (rel) => fs.readFileSync(path.join(ROOT, rel), 'utf8');

describe('Phase 10 Citizen Complaint Workflow UX & AI Suggestion Regression Tests', () => {
  test('Irrelevant or meaningless text ("meow", short strings) produces no confident category and never fabricates confidence', () => {
    const meow = analyzeComplaintText('meow');
    assert.equal(meow.isConfident, false);
    assert.equal(meow.categoryId, null);
    assert.deepEqual(meow.matchedKeywords, []);
    assert.equal(suggestCategoryFromText('meow'), null);

    const tooShort = analyzeComplaintText('hi');
    assert.equal(tooShort.isConfident, false);
    assert.equal(tooShort.categoryId, null);
    assert.equal(tooShort.reasonCode, 'TOO_SHORT');
  });

  test('Valid English road hazard text produces accurate suggestion with matching keywords', () => {
    const res = analyzeComplaintText('There is a large pothole near the bus stop.');
    assert.equal(res.isConfident, true);
    assert.equal(res.categoryId, 'roads');
    assert.ok(res.matchedKeywords.includes('pothole'));
  });

  test('Tamil complaint description is classified accurately using Tamil lexicon', () => {
    const tamilRoad = analyzeComplaintText('தார் சாலையில் பெரிய பள்ளம் மற்றும் குழி உள்ளது');
    assert.equal(tamilRoad.isConfident, true);
    assert.equal(tamilRoad.categoryId, 'roads');
    assert.ok(tamilRoad.matchedKeywords.length > 0);
  });

  test('Ambiguous multi-category text returns alternatives without forcing a single category', () => {
    const ambiguous = analyzeComplaintText('pothole and garbage');
    assert.equal(ambiguous.isConfident, false);
    assert.equal(ambiguous.reasonCode, 'AMBIGUOUS');
    assert.ok(ambiguous.alternatives.includes('roads'));
    assert.ok(ambiguous.alternatives.includes('waste'));
  });

  test('ReportComplaintPage supports Keep My Selection, Dismiss, respects isConfident, and never auto-overwrites user selection', () => {
    const src = readSrc('src/pages/citizen/ReportComplaintPage.jsx');
    assert.match(src, /Boolean\(res\.isConfident\) && Boolean\(res\.category\)/);
    assert.match(src, /suggestionKeepMySelection/);
    assert.match(src, /suggestionDismiss/);
    assert.match(src, /no-match-category-banner/);
    assert.match(src, /ambiguous-category-banner/);
    assert.match(src, /aria-pressed=\{isSelected\}/);
  });

  test('Step 2 removes stock Unsplash fallback and ImageUploadManager supports drag-drop, replace, and failed upload retry', () => {
    const reportSrc = readSrc('src/pages/citizen/ReportComplaintPage.jsx');
    assert.equal(reportSrc.includes('images.unsplash.com'), false);
    assert.match(reportSrc, /allowSampleDemo=\{false\}/);

    const uploadSrc = readSrc('src/components/common/ImageUploadManager.jsx');
    assert.match(uploadSrc, /onDragOver=\{handleDragOver\}/);
    assert.match(uploadSrc, /onDrop=\{handleDrop\}/);
    assert.match(uploadSrc, /handleTriggerReplace/);
    assert.match(uploadSrc, /item\.uploadStatus === 'failed'/);
  });

  test('Defect measurement rejects invalid references and separates Pixel vs Physical measurements cleanly', () => {
    assert.equal(computeCalibratedMeasurement({ markerType: 'NONE' }).calibrated, false);
    assert.equal(
      computeCalibratedMeasurement({
        markerType: 'CUSTOM_MARKER',
        customMarkerCm: '0',
        markerPixelSpan: '120',
        defectLengthPx: '240',
        defectWidthPx: '160'
      }).calibrated,
      false
    );
    assert.equal(
      computeCalibratedMeasurement({
        markerType: 'A4_SHEET',
        markerPixelSpan: '5',
        defectLengthPx: '240',
        defectWidthPx: '160'
      }).calibrated,
      false
    );

    const valid = computeCalibratedMeasurement({
      markerType: 'A4_SHEET',
      markerPixelSpan: '100',
      defectLengthPx: '200',
      defectWidthPx: '100'
    });
    assert.equal(valid.calibrated, true);
    assert.equal(valid.estimatedLengthCm, 59.4);
    assert.equal(valid.estimatedWidthCm, 29.7);

    const reportSrc = readSrc('src/pages/citizen/ReportComplaintPage.jsx');
    assert.match(reportSrc, /measurementPixelGroupTitle/);
    assert.match(reportSrc, /measurementPhysicalGroupTitle/);
    assert.match(reportSrc, /measurementNotVerifiedNotice/);
  });

  test('Step 3 preserves null coordinates on GPS denial, validates coordinate ranges, and Step 4 handles null coordinates & duplicate submit guard', () => {
    const src = readSrc('src/pages/citizen/ReportComplaintPage.jsx');
    assert.match(src, /lat < -90 \|\| lat > 90/);
    assert.match(src, /lng < -180 \|\| lng > 180/);
    assert.match(src, /submitInFlightRef\.current \|\| submitting/);
    assert.match(src, /formData\.coordinates\?\.lat != null && formData\.coordinates\?\.lng != null/);
    assert.match(src, /ai-transparency-panel/);
  });

  test('English and Tamil locales have 100% parity for all new citizen workflow keys', () => {
    const en = JSON.parse(readSrc('src/locales/en.json'));
    const ta = JSON.parse(readSrc('src/locales/ta.json'));

    const keys = [
      'suggestionMatchTitle',
      'suggestionNoMatchTitle',
      'suggestionNoMatchDesc',
      'suggestionAmbiguousTitle',
      'suggestionAmbiguousDesc',
      'suggestionKeepMySelection',
      'suggestionDismiss',
      'measurementTitle',
      'measurementPixelGroupTitle',
      'measurementPhysicalGroupTitle',
      'measurementNotVerifiedNotice',
      'locationCoordsPending',
      'reviewNoPhotos',
      'reviewCoordsPending',
      'reviewEditBtn',
      'aiTransparencyTitle',
      'aiCapTriage',
      'aiCapVision',
      'aiAdvisoryDisclaimer'
    ];

    for (const k of keys) {
      assert.ok(en.reportComplaint[k], `Missing en.json reportComplaint.${k}`);
      assert.ok(ta.reportComplaint[k], `Missing ta.json reportComplaint.${k}`);
      assert.notEqual(ta.reportComplaint[k], en.reportComplaint[k], `ta.json reportComplaint.${k} must be translated`);
    }
  });
});
