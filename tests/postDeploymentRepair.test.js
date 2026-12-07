import { test, describe } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';

import { firebaseAuthService } from '../src/services/firebaseAuth.js';

const ROOT = process.cwd();
const readSrc = (rel) => fs.readFileSync(path.join(ROOT, rel), 'utf8');

describe('Phase 10 Post-Deployment Repair Regression Tests', () => {
  test('Issue A: firebaseAuthService exposes handleGoogleRedirectResult and signInWithGoogle falls back to signInWithRedirect on popup-blocked', async () => {
    assert.equal(typeof firebaseAuthService.handleGoogleRedirectResult, 'function');
    const result = await firebaseAuthService.handleGoogleRedirectResult();
    assert.equal(result, null);

    const firebaseAuthSrc = readSrc('src/services/firebaseAuth.js');
    assert.match(firebaseAuthSrc, /signInWithRedirect/);
    assert.match(firebaseAuthSrc, /auth\/popup-blocked/);
    assert.match(firebaseAuthSrc, /getRedirectResult/);

    const loginSrc = readSrc('src/pages/public/LoginPage.jsx');
    assert.match(loginSrc, /handleGoogleRedirectResult/);
    assert.match(loginSrc, /redirectInitiated/);
  });

  test('Issue B: LoginPage preserves specific resend verification error details', () => {
    const loginSrc = readSrc('src/pages/public/LoginPage.jsx');
    assert.match(loginSrc, /err\?\.message\s*\|\|\s*'Unable to send verification email/);
  });

  test('Issue C: LoginPage enforces Resident Citizen vs Municipal Staff tab role boundary', () => {
    const loginSrc = readSrc('src/pages/public/LoginPage.jsx');
    assert.match(loginSrc, /const isStaffRole = \['OFFICER', 'SUPERVISOR', 'WORKER', 'ADMIN'\]\.includes\(user\.role\)/);
    assert.match(loginSrc, /selectedRole === 'CITIZEN' && isStaffRole/);
    assert.match(loginSrc, /selectedRole === 'OFFICER' && !isStaffRole/);
  });

  test('Issue D: firebaseAuth registerCitizen defers backend session creation until email verification completes', () => {
    const firebaseAuthSrc = readSrc('src/services/firebaseAuth.js');
    assert.match(firebaseAuthSrc, /sendEmailVerification\(firebaseUser/);
    assert.match(firebaseAuthSrc, /completeVerifiedRegistration:/);
    assert.match(firebaseAuthSrc, /exchangeFirebaseSession\(idToken/);
  });

  test('Issue H: ReportComplaintPage Intake & Verification Notice uses i18n keys with full en/ta parity', () => {
    const reportSrc = readSrc('src/pages/citizen/ReportComplaintPage.jsx');
    const enLocale = JSON.parse(readSrc('src/locales/en.json'));
    const taLocale = JSON.parse(readSrc('src/locales/ta.json'));

    const requiredKeys = [
      'intakeNoticeTitle',
      'intakeNoticeBadge',
      'intakeNoticeSelectedCategory',
      'intakeNoticeRegisteredUnder',
      'intakeNoticeAutomatedTriageLabel',
      'intakeNoticeAutomatedTriageDesc',
      'intakeNoticeSpatialLabel',
      'intakeNoticeSpatialDesc',
      'intakeNoticeOfficerLabel',
      'intakeNoticeOfficerDesc',
      'intakeNoticeFooter'
    ];

    for (const key of requiredKeys) {
      assert.ok(
        reportSrc.includes(`t('reportComplaint.${key}'`),
        `ReportComplaintPage.jsx must use t('reportComplaint.${key}')`
      );
      assert.ok(
        enLocale.reportComplaint[key] && enLocale.reportComplaint[key].trim().length > 0,
        `en.json missing reportComplaint.${key}`
      );
      assert.ok(
        taLocale.reportComplaint[key] && taLocale.reportComplaint[key].trim().length > 0,
        `ta.json missing reportComplaint.${key}`
      );
      assert.notEqual(
        taLocale.reportComplaint[key],
        enLocale.reportComplaint[key],
        `ta.json reportComplaint.${key} must be translated into Tamil`
      );
    }

    assert.equal(reportSrc.includes('>Intake & Verification Notice<'), false);
    assert.equal(reportSrc.includes('Automated Screening\n'), false);
    assert.equal(reportSrc.includes('Deterministic Civic Triage Engine'), false);
  });
});
