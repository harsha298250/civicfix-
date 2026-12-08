import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';

const read = (rel) => fs.readFileSync(path.resolve(rel), 'utf8');

test('Stage 2.8.1 Defect 2 — application.yml uses valid gemini-2.5-flash default & UI distinguishes Gemini statuses', () => {
  const yml = read('backend/src/main/resources/application.yml');
  assert.match(yml, /gemini-model:\s*\$\{AI_VISION_MODEL_GEMINI:gemini-2\.5-flash\}/);
  assert.doesNotMatch(yml, /gemini-3\.8-flash/);

  const panel = read('src/components/citizen/SmartVisionPanel.jsx');
  assert.match(panel, /DISABLED_ON_SERVER/);
  assert.match(panel, /MISSING_CREDENTIALS/);
  assert.match(panel, /API_ERROR/);
  assert.match(panel, /TIMEOUT/);
  assert.match(panel, /INVALID_RESPONSE/);
});

test('Stage 2.8.1 Defect 3 — ImageUploadManager enforces secure context, track readyState, device switching, and full error mapping', () => {
  const cam = read('src/components/common/ImageUploadManager.jsx');
  assert.match(cam, /isSecureContext === false/);
  assert.match(cam, /NotAllowedError/);
  assert.match(cam, /NotFoundError/);
  assert.match(cam, /NotReadableError/);
  assert.match(cam, /OverconstrainedError/);
  assert.match(cam, /enumerateDevices/);
  assert.match(cam, /readyState !== 'live'/);
  assert.match(cam, /disabled=\{!cameraStream \|\| !cameraReady \|\| Boolean\(cameraError\)\}/);
});

test('Stage 2.8.1 Defect 4 — CitizenLayout prevents nav label wrapping/collision and provides mobile/tablet menu', () => {
  const layout = read('src/components/layout/CitizenLayout.jsx');
  assert.match(layout, /whitespace-nowrap shrink-0/);
  assert.match(layout, /Toggle navigation menu/);
  assert.match(layout, /mobileMenuOpen/);
});

test('Stage 2.8.1 Defect 5 — ReportComplaintPage clears stale measurements when primary photo or marker changes', () => {
  const page = read('src/pages/citizen/ReportComplaintPage.jsx');
  assert.match(page, /primaryChanged/);
  assert.match(page, /calibrationReferenceType:\s*'NONE'/);
  assert.match(page, /markerPixelSpan:\s*''/);
  assert.match(page, /defectLengthPx:\s*''/);
});
