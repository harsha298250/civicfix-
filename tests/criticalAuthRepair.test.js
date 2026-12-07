import { test, describe } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';

const ROOT = process.cwd();
const readSrc = (rel) => fs.readFileSync(path.join(ROOT, rel), 'utf8');

describe('Critical Production Auth, Connectivity & UI Repair Tests', () => {
  test('apiClient caches CSRF token from /api/auth/csrf JSON body for cross-site SPA fallback and uses 45s cold-start timeout on auth/health', () => {
    const src = readSrc('src/services/apiClient.js');
    assert.match(src, /let cachedCsrfToken = null;/);
    assert.match(src, /getCookie\('XSRF-TOKEN'\) \|\| cachedCsrfToken/);
    assert.match(src, /endpoint\.includes\('\/auth\/csrf'\) && data\?\.data\?\.token/);
    assert.match(src, /checkHealth: \(\) => apiRequest\('\/health', \{ timeout: 45000 \}\)/);
    assert.match(src, /getCurrentUser: \(\) => apiRequest\('\/auth\/me', \{ timeout: 45000 \}\)/);
    assert.match(src, /timeout: 45000/);
  });

  test('authService.logout calls apiClient.auth.logout before firebaseAuthService.signOut so Bearer token is preserved', () => {
    const src = readSrc('src/services/authService.js');
    const apiLogoutIdx = src.indexOf('await apiClient.auth.logout()');
    const fbSignOutIdx = src.indexOf('await firebaseAuthService.signOut()');
    assert.ok(apiLogoutIdx > -1 && fbSignOutIdx > -1);
    assert.ok(apiLogoutIdx < fbSignOutIdx, 'Backend logout must run before Firebase signOut clears Bearer token');
  });

  test('LoginPage clears serverUnreachable on success, retries wake-up health check, and localizes all login strings', () => {
    const src = readSrc('src/pages/public/LoginPage.jsx');
    assert.match(src, /setServerUnreachable\(false\)/);
    assert.match(src, /setTimeout\(\(\) => runHealthProbe\(false\), 6000\)/);
    assert.match(src, /t\('auth\.rememberMe'\)/);
    assert.match(src, /t\('auth\.continueWithGoogle'\)/);
    assert.match(src, /t\('auth\.backendConnected'\)/);
    assert.match(src, /t\('auth\.staffAccountTabHint'\)/);

    const en = JSON.parse(readSrc('src/locales/en.json'));
    const ta = JSON.parse(readSrc('src/locales/ta.json'));
    const keys = [
      'rememberMe',
      'orContinueWith',
      'continueWithGoogle',
      'connectingGoogle',
      'backendConnected',
      'backendUnreachable',
      'firebaseEmailHint',
      'standardIdentifierHint',
      'staffAccountTabHint'
    ];
    for (const k of keys) {
      assert.ok(en.auth[k], `Missing en.json auth.${k}`);
      assert.ok(ta.auth[k], `Missing ta.json auth.${k}`);
      assert.notEqual(ta.auth[k], en.auth[k], `ta.json auth.${k} must be translated`);
    }
  });

  test('NotFoundPage safely handles null currentUser/currentPersona without throwing TypeError', () => {
    const src = readSrc('src/pages/NotFoundPage.jsx');
    assert.match(src, /activeUser\?\.role/);
    assert.match(src, /return '\/login';/);
    assert.equal(src.includes('currentPersona.role'), false);
  });

  test('PublicLayout compacts mobile header controls to prevent 375px/430px wrapping and clipping', () => {
    const src = readSrc('src/components/layout/PublicLayout.jsx');
    assert.match(src, /hidden sm:inline-flex[\s\S]*?<InstallPwaButton \/>/);
    assert.match(src, /hidden sm:inline[\s\S]*?citizenDashboard\.reportNewDefect/);
  });
});
