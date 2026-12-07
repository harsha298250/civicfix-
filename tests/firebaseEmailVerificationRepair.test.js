import { test, describe } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';

import { maskEmail, mapFirebaseAuthError } from '../src/services/firebaseAuth.js';

const ROOT = process.cwd();
const readSrc = (rel) => fs.readFileSync(path.join(ROOT, rel), 'utf8');

describe('Firebase Auth, Google Sign-In & Email Verification Repair Tests', () => {
  test('maskEmail safely masks local part while preserving domain', () => {
    assert.equal(maskEmail('janedoe@example.com'), 'ja*****@example.com');
    assert.equal(maskEmail('a@example.com'), 'a**@example.com');
    assert.equal(maskEmail(''), '');
  });

  test('mapFirebaseAuthError provides specific actionable messages for Google & verification errors', () => {
    assert.match(mapFirebaseAuthError({ code: 'auth/operation-not-allowed' }), /enable it in Firebase Console/);
    assert.match(mapFirebaseAuthError({ code: 'auth/unauthorized-domain' }), /civicfix-frontend-qkgw\.onrender\.com/);
    assert.match(mapFirebaseAuthError({ code: 'auth/internal-error' }), /auth\/internal-error/);
    assert.match(mapFirebaseAuthError({ code: 'auth/account-exists-with-different-credential' }), /different sign-in method/);
  });

  test('firebaseAuth.js defers backend session creation until emailVerified is true and supports redirect fallback + unverified recovery', () => {
    const src = readSrc('src/services/firebaseAuth.js');
    // registerCitizen returns PENDING_VERIFICATION without calling createFirebaseSession
    const regStart = src.indexOf('registerCitizen:');
    const completeStart = src.indexOf('completeVerifiedRegistration:');
    const regBlock = src.slice(regStart, completeStart);
    assert.match(regBlock, /sendEmailVerification\(firebaseUser, getVerificationActionCodeSettings\(\)\)/);
    assert.match(regBlock, /status: 'PENDING_VERIFICATION'/);
    assert.equal(regBlock.includes('createFirebaseSession'), false);

    // completeVerifiedRegistration reloads user and checks emailVerified before exchangeFirebaseSession
    const recoverStart = src.indexOf('recoverUnverifiedAccount:');
    const completeBlock = src.slice(completeStart, recoverStart);
    assert.match(completeBlock, /await reload\(auth\.currentUser\)/);
    assert.match(completeBlock, /if \(!auth\.currentUser\.emailVerified\)/);
    assert.match(completeBlock, /exchangeFirebaseSession\(idToken/);

    // Google fallback includes auth/internal-error with loop guard
    assert.match(src, /civicfix_google_redirect_attempted/);
    assert.match(src, /fbErr\?\.code === 'auth\/internal-error'/);
  });

  test('RegisterPage implements verification-pending UI, masked email, resend cooldown, and unverified recovery', () => {
    const src = readSrc('src/pages/public/RegisterPage.jsx');
    assert.match(src, /Verification email sent successfully\./);
    assert.match(src, /Please check your inbox and click the verification link to activate your CivicFix account\./);
    assert.match(src, /Check Verification Status/);
    assert.match(src, /Resend Verification Email/);
    assert.match(src, /Back to Login/);
    assert.match(src, /handleRecoverExistingAccount/);
    assert.equal(src.includes('handleGoogleRedirectResult'), false);
  });

  test('VerifyEmailPage and LoginPage support completing verified registration and unverified login recovery', () => {
    const verifySrc = readSrc('src/pages/public/VerifyEmailPage.jsx');
    assert.match(verifySrc, /completeVerifiedRegistration/);
    assert.match(verifySrc, /Continue to Citizen Dashboard/);

    const loginSrc = readSrc('src/pages/public/LoginPage.jsx');
    assert.match(loginSrc, /completeVerifiedRegistration/);
    assert.match(loginSrc, /I Have Verified/);
  });
});
