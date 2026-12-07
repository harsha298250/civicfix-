import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';

const ROOT = process.cwd();
const readSrc = (rel) => fs.readFileSync(path.join(ROOT, rel), 'utf8');

test('Issue A/E: firebaseAuth.js maps auth/internal-error, auth/missing-email, and preserves reset enumeration safety', async () => {
  const { mapFirebaseAuthError } = await import('../src/services/firebaseAuth.js');
  assert.match(mapFirebaseAuthError({ code: 'auth/internal-error' }), /auth\/internal-error|configuration or provider error/i);
  assert.match(mapFirebaseAuthError({ code: 'auth/missing-email' }), /email address/i);
  assert.match(mapFirebaseAuthError({ code: 'auth/expired-action-code' }), /expired/i);

  const fbSrc = readSrc('src/services/firebaseAuth.js');
  assert.match(fbSrc, /fbErr\?\.code === 'auth\/user-not-found'/);
});

test('Issue B: WorkerLayout.jsx disables task-scoped nav items when activeTaskId is null', () => {
  const src = readSrc('src/components/layout/WorkerLayout.jsx');
  assert.match(src, /disabled:\s*!activeTaskId/);
  assert.match(src, /aria-disabled="true"/);
});

test('Issue D: ComplaintReviewPage.jsx and SupervisorEscalationsPage.jsx do not fall back to hardcoded VERIFIED_FIELD_WORKERS', () => {
  const reviewSrc = readSrc('src/pages/officer/ComplaintReviewPage.jsx');
  assert.doesNotMatch(reviewSrc, /VERIFIED_FIELD_WORKERS/);
  assert.match(reviewSrc, /officerService\.getFieldWorkers\(\)/);

  const supSrc = readSrc('src/pages/supervisor/SupervisorEscalationsPage.jsx');
  assert.doesNotMatch(supSrc, /setAvailableWorkers\(VERIFIED_FIELD_WORKERS\)/);
});

test('Issue G/H/I/J: AdminDashboard, AuditLogsPage, PlatformActivityPage, and AdminLayout remediations', () => {
  const dashSrc = readSrc('src/pages/admin/AdminDashboard.jsx');
  assert.match(dashSrc, /Promise\.allSettled/);
  assert.match(dashSrc, /'Unavailable'/);

  const auditSrc = readSrc('src/pages/admin/AuditLogsPage.jsx');
  assert.doesNotMatch(auditSrc, /Immutable System Audit Logs/);
  assert.match(auditSrc, /System Audit Event Ledger/);
  assert.match(auditSrc, /downloadAuditLogsCsv/);

  const activitySrc = readSrc('src/pages/admin/PlatformActivityPage.jsx');
  assert.doesNotMatch(activitySrc, /18 Active Crews|94\.8% on-time|14,290 classifications run/);
  assert.match(activitySrc, /Promise\.allSettled/);

  const layoutSrc = readSrc('src/components/layout/AdminLayout.jsx');
  assert.match(layoutSrc, /import\.meta\.env\.VITE_DEMO_MODE === 'true'/);
  assert.match(layoutSrc, /PRODUCTION ENVIRONMENT/);
});
