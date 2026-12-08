import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { analyzeDefectImagePixels, computeCalibratedMeasurement } from '../src/utils/defectMeasurement.js';

function makeBuffer(width, height, fill = [140, 140, 140]) {
  const data = new Uint8ClampedArray(width * height * 4);
  for (let i = 0; i < width * height; i++) {
    data[i * 4] = fill[0];
    data[i * 4 + 1] = fill[1];
    data[i * 4 + 2] = fill[2];
    data[i * 4 + 3] = 255;
  }
  return data;
}

function paintRect(data, imgWidth, x0, y0, w, h, rgb) {
  for (let y = y0; y < y0 + h; y++) {
    for (let x = x0; x < x0 + w; x++) {
      const idx = (y * imgWidth + x) * 4;
      data[idx] = rgb[0];
      data[idx + 1] = rgb[1];
      data[idx + 2] = rgb[2];
    }
  }
}

test('Stage 2.8 Measurement — never assumes A4 sheet when markerType is NONE', () => {
  const w = 200;
  const h = 200;
  const data = makeBuffer(w, h, [145, 145, 145]);
  paintRect(data, w, 20, 20, 40, 25, [245, 245, 245]); // bright rectangle
  paintRect(data, w, 90, 90, 50, 40, [30, 30, 30]);    // localized dark defect

  const res = analyzeDefectImagePixels({ width: w, height: h, data }, 'NONE');
  assert.equal(res.calibrated, false);
  assert.equal(res.markerDetected, false);
  assert.equal(res.measurementLabel, 'Pixel estimate');
  assert.equal(res.estimatedLengthCm, null);
});

test('Stage 2.8 Measurement — rejects whole-image / group-photo dark rectangle false positives', () => {
  const w = 200;
  const h = 200;
  const data = makeBuffer(w, h, [150, 150, 150]);
  // Dark region spanning 60% of frame and touching 3 edges
  paintRect(data, w, 0, 0, 180, 130, [25, 25, 25]);

  const res = analyzeDefectImagePixels({ width: w, height: h, data }, 'A4_SHEET');
  assert.equal(res.defectDetected, false);
  assert.equal(res.calibrated, false);
  assert.equal(res.measurementLabel, 'Not measurable');
});

test('Stage 2.8 Measurement — rejects dark or tiny images', () => {
  const darkData = makeBuffer(200, 200, [10, 10, 10]);
  const darkRes = analyzeDefectImagePixels({ width: 200, height: 200, data: darkData }, 'A4_SHEET');
  assert.equal(darkRes.imageSuitable, false);
  assert.equal(darkRes.calibrated, false);
  assert.equal(darkRes.measurementLabel, 'Not measurable');

  const tinyData = makeBuffer(32, 32, [130, 130, 130]);
  const tinyRes = analyzeDefectImagePixels({ width: 32, height: 32, data: tinyData }, 'A4_SHEET');
  assert.equal(tinyRes.imageSuitable, false);
  assert.equal(tinyRes.calibrated, false);
});

test('Stage 2.8 Measurement — rejects non-coplanar or tiny reference markers', () => {
  const nonCoplanar = computeCalibratedMeasurement({
    markerType: 'A4_SHEET',
    markerPixelSpan: 100,
    defectLengthPx: 120,
    defectWidthPx: 80,
    coplanarConfirmed: false
  });
  assert.equal(nonCoplanar.calibrated, false);
  assert.equal(nonCoplanar.measurementLabel, 'Pixel estimate');

  const tinyMarker = computeCalibratedMeasurement({
    markerType: 'A4_SHEET',
    markerPixelSpan: 8,
    defectLengthPx: 120,
    defectWidthPx: 80
  });
  assert.equal(tinyMarker.calibrated, false);
  assert.equal(tinyMarker.estimatedLengthCm, null);
});

test('Stage 2.8 Measurement — valid coplanar marker returns Calibrated estimate without depth', () => {
  const res = computeCalibratedMeasurement({
    markerType: 'A4_SHEET',
    markerPixelSpan: 100,
    defectLengthPx: 150,
    defectWidthPx: 100,
    coplanarConfirmed: true
  });
  assert.equal(res.calibrated, true);
  assert.equal(res.measurementLabel, 'Calibrated estimate');
  assert.equal(res.estimatedLengthCm, 44.6);
  assert.match(res.limitationNote, /Depth is NOT measured/i);
});

test('Stage 2.8 SmartVisionPanel & ReportComplaintPage separate local AI vs optional external Gemini consent', () => {
  const panelSrc = fs.readFileSync(path.resolve('src/components/citizen/SmartVisionPanel.jsx'), 'utf8');
  const pageSrc = fs.readFileSync(path.resolve('src/pages/citizen/ReportComplaintPage.jsx'), 'utf8');
  const svcSrc = fs.readFileSync(path.resolve('src/services/complaintService.js'), 'utf8');

  assert.match(panelSrc, /Local CivicFix AI Analysis \(YOLO11n\)/);
  assert.match(panelSrc, /Optional External AI Analysis/);
  assert.match(panelSrc, /Confirm suggestion/);
  assert.match(panelSrc, /Change category/);
  assert.match(panelSrc, /Edit description/);
  assert.match(panelSrc, /Remove photograph/);
  assert.match(pageSrc, /<SmartVisionPanel/);
  assert.match(svcSrc, /analyzeSmartVision:/);
});
