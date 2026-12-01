import { describe, it } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import esbuild from 'esbuild';
import React from 'react';
import { renderToString } from 'react-dom/server';

describe('Phase 9 Stage B Remediation Tests (Hydration, i18n, A11y, CSP)', () => {
  const rootDir = process.cwd();

  async function buildRoleRouteHarness(contextValue) {
    const outFile = path.join(rootDir, 'node_modules', '.cache', `p9-role-route-${contextValue.sessionLoading ? 'loading' : (contextValue.currentUser?.role || 'anon')}.mjs`);
    fs.mkdirSync(path.dirname(outFile), { recursive: true });

    const stubPlugin = {
      name: 'stub-p9-app-ctx',
      setup(build) {
        build.onResolve({ filter: /context\/AppContext$/ }, () => ({
          path: 'app-ctx-stub',
          namespace: 'stub'
        }));
        build.onLoad({ filter: /^app-ctx-stub$/, namespace: 'stub' }, () => ({
          contents: `export const useApp = () => (${JSON.stringify(contextValue)});`,
          loader: 'js'
        }));
        build.onResolve({ filter: /^react-router-dom$/ }, () => ({
          path: 'rrd-stub',
          namespace: 'stub'
        }));
        build.onLoad({ filter: /^rrd-stub$/, namespace: 'stub' }, () => ({
          contents: `import React from 'react'; export const Navigate = ({ to }) => React.createElement('div', { 'data-redirect': to }, 'REDIRECT:' + to);`,
          loader: 'js'
        }));
      }
    };

    await esbuild.build({
      entryPoints: [path.join(rootDir, 'src', 'components', 'common', 'RoleRoute.jsx')],
      outfile: outFile,
      bundle: true,
      format: 'esm',
      platform: 'node',
      external: ['react', 'react-dom'],
      plugins: [stubPlugin],
      loader: { '.jsx': 'jsx', '.js': 'js' }
    });

    const mod = await import(`${pathToFileURL(outFile).href}?t=${Date.now()}`);
    return mod.RoleRoute;
  }

  it('B1: RoleRoute pauses redirect while sessionLoading is true and enforces 5-role routing once settled', async () => {
    const LoadingRoleRoute = await buildRoleRouteHarness({ currentUser: null, sessionLoading: true });
    const loadingHtml = renderToString(
      React.createElement(LoadingRoleRoute, { allowedRoles: ['CITIZEN'] }, React.createElement('div', null, 'CITIZEN_PAGE'))
    );
    assert.ok(loadingHtml.includes('Verifying authenticated session'), 'Pending session check must not premature-redirect to /login');
    assert.ok(!loadingHtml.includes('REDIRECT:/login'));

    const AnonRoleRoute = await buildRoleRouteHarness({ currentUser: null, sessionLoading: false });
    const anonHtml = renderToString(
      React.createElement(AnonRoleRoute, { allowedRoles: ['CITIZEN'] }, React.createElement('div', null, 'CITIZEN_PAGE'))
    );
    assert.ok(anonHtml.includes('REDIRECT:/login'), 'Settled unauthenticated visitor must redirect to /login');

    const WrongRoleRoute = await buildRoleRouteHarness({ currentUser: { id: 'u-1', role: 'CITIZEN' }, sessionLoading: false });
    const wrongRoleHtml = renderToString(
      React.createElement(WrongRoleRoute, { allowedRoles: ['OFFICER'] }, React.createElement('div', null, 'OFFICER_PAGE'))
    );
    assert.ok(wrongRoleHtml.includes('REDIRECT:/citizen/dashboard'), 'Wrong role must redirect to own role home');

    for (const role of ['CITIZEN', 'WORKER', 'OFFICER', 'SUPERVISOR', 'ADMIN']) {
      const HydratedRoute = await buildRoleRouteHarness({ currentUser: { id: 'u-1', role }, sessionLoading: false });
      const okHtml = renderToString(
        React.createElement(HydratedRoute, { allowedRoles: [role] }, React.createElement('div', null, `OK_${role}`))
      );
      assert.ok(okHtml.includes(`OK_${role}`), `${role} session must render authorized workspace after reload hydration`);
    }
  });

  it('B2: English and Tamil status keys include ESCALATED and CLOSED, and OfficerDashboard avoids double colons', () => {
    const en = JSON.parse(fs.readFileSync(path.join(rootDir, 'src', 'locales', 'en.json'), 'utf8'));
    const ta = JSON.parse(fs.readFileSync(path.join(rootDir, 'src', 'locales', 'ta.json'), 'utf8'));

    assert.equal(en.status.ESCALATED, 'SLA Escalated');
    assert.equal(en.status.CLOSED, 'Closed');
    assert.ok(ta.status.ESCALATED && !ta.status.ESCALATED.startsWith('status.'));
    assert.ok(ta.status.CLOSED && !ta.status.CLOSED.startsWith('status.'));

    const officerDash = fs.readFileSync(path.join(rootDir, 'src', 'pages', 'officer', 'OfficerDashboard.jsx'), 'utf8');
    assert.ok(!officerDash.includes("t('citizenDashboard.meanTriageLatency')}:"));
    assert.ok(!officerDash.includes("t('citizenDashboard.inspectionPrecision')}:"));
    assert.ok(!officerDash.includes("t('citizenDashboard.duplicateDetection')}:"));
  });

  it('B3: Previously unlabeled dashboard controls and Worker h1 landmark are present', () => {
    const citizenDash = fs.readFileSync(path.join(rootDir, 'src', 'pages', 'citizen', 'CitizenDashboard.jsx'), 'utf8');
    const officerLayout = fs.readFileSync(path.join(rootDir, 'src', 'components', 'layout', 'OfficerLayout.jsx'), 'utf8');
    const reportPage = fs.readFileSync(path.join(rootDir, 'src', 'pages', 'citizen', 'ReportComplaintPage.jsx'), 'utf8');
    const supervisorPage = fs.readFileSync(path.join(rootDir, 'src', 'pages', 'supervisor', 'SupervisorEscalationsPage.jsx'), 'utf8');
    const workerDash = fs.readFileSync(path.join(rootDir, 'src', 'pages', 'worker', 'WorkerDashboard.jsx'), 'utf8');

    assert.ok(citizenDash.includes('aria-label={t(\'citizenDashboard.searchPlaceholder\')}'));
    assert.ok(officerLayout.includes('aria-label={t(\'officer.searchPlaceholder\')}'));
    assert.ok(reportPage.includes('htmlFor="complaint-priority"') && reportPage.includes('id="complaint-priority"'));
    assert.ok(supervisorPage.includes('htmlFor="supervisor-ward-filter"') && supervisorPage.includes('htmlFor="supervisor-category-filter"'));
    assert.ok(workerDash.includes('<h1 '));
  });

  it('B4: index.html has no inline script and nginx.conf + render.yaml emit strict script-src self CSP', () => {
    const html = fs.readFileSync(path.join(rootDir, 'index.html'), 'utf8');
    const nginx = fs.readFileSync(path.join(rootDir, 'nginx.conf'), 'utf8');
    const render = fs.readFileSync(path.join(rootDir, 'render.yaml'), 'utf8');

    assert.ok(!/<script(?![^>]*\bsrc=)/i.test(html), 'index.html must not contain any inline <script> tag');
    assert.ok(html.includes('src="/theme-init.js"'));
    assert.ok(nginx.includes('Content-Security-Policy') && nginx.includes("script-src 'self'"));
    assert.ok(render.includes('Content-Security-Policy') && render.includes("script-src 'self'"));
    assert.ok(!nginx.includes("'unsafe-eval'") && !render.includes("'unsafe-eval'"));
  });
});
