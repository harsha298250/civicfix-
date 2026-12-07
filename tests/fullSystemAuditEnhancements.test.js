import { test, describe } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';

import { computeDensityHotspots } from '../src/utils/gisHeatmap.js';
import { clusterComplaints } from '../src/utils/gisClustering.js';
import {
  pointToSegmentDistanceMeters,
  findIssuesAlongRoute,
  classifyRouteIssue,
  fetchOsrmRoutes
} from '../src/utils/civicNavigation.js';

const ROOT = process.cwd();
const readSrc = (rel) => fs.readFileSync(path.join(ROOT, rel), 'utf8');

describe('Full System Audit — Mobile UX, Heatmap, Clustering & Civic Navigation Tests', () => {
  test('Phase 1: CitizenLayout and TamilNaduOverviewMap eliminate mobile header/toolbar overlap', () => {
    const citizenLayout = readSrc('src/components/layout/CitizenLayout.jsx');
    assert.match(citizenLayout, /hidden sm:inline-flex[\s\S]*?<InstallPwaButton \/>/);
    assert.match(citizenLayout, /overflow-x-hidden/);

    const mapSrc = readSrc('src/components/common/TamilNaduOverviewMap.jsx');
    assert.match(mapSrc, /L\.control\.zoom\(\{ position: 'bottomright' \}\)/);
    assert.match(mapSrc, /overflow-x-auto whitespace-nowrap/);
  });

  test('Phase 4: computeDensityHotspots respects aggregated counts and normalizes intensity', () => {
    const complaints = [
      { id: 'c1', priority: 'CRITICAL', count: 5, location: { coordinates: { lat: 13.0827, lng: 80.2707 } } },
      { id: 'c2', priority: 'LOW', count: 1, location: { coordinates: { lat: 13.0828, lng: 80.2708 } } },
      { id: 'c3', priority: 'LOW', count: 1, location: { coordinates: { lat: 11.0168, lng: 76.9558 } } }
    ];
    const hotspots = computeDensityHotspots(complaints, 400);
    assert.equal(hotspots.length, 2);
    assert.equal(hotspots[0].count, 6);
    assert.equal(hotspots[0].normalizedIntensity, 1);
    assert.ok(hotspots[1].normalizedIntensity < 1);
  });

  test('Phase 4: clusterComplaints sums aggregated counts and spiderfies co-located markers at zoom >= 15', () => {
    const aggCluster = clusterComplaints(
      [
        { id: 'a1', priority: 'HIGH', count: 10, location: { coordinates: { lat: 13.08, lng: 80.27 } } },
        { id: 'a2', priority: 'LOW', count: 1, location: { coordinates: { lat: 13.0801, lng: 80.2701 } } }
      ],
      10,
      50
    );
    assert.equal(aggCluster.length, 1);
    assert.equal(aggCluster[0].count, 11);

    const coLocated = clusterComplaints(
      [
        { id: 's1', priority: 'HIGH', location: { coordinates: { lat: 13.0827, lng: 80.2707 } } },
        { id: 's2', priority: 'LOW', location: { coordinates: { lat: 13.0827, lng: 80.2707 } } }
      ],
      16,
      50
    );
    assert.equal(coLocated.length, 2);
    assert.notEqual(`${coLocated[0].lat},${coLocated[0].lng}`, `${coLocated[1].lat},${coLocated[1].lng}`);
  });

  test('Phase 5: Civic Navigation filters issues along route polyline, deduplicates, and separates unverified reports', async () => {
    const distOnLine = pointToSegmentDistanceMeters(13.0827, 80.275, 13.0827, 80.27, 13.0827, 80.28);
    assert.ok(distOnLine < 5);

    const route = [
      [13.0827, 80.27],
      [13.0827, 80.28]
    ];
    const complaints = [
      { id: 'r1', category: 'ROADS', status: 'IN_PROGRESS', priority: 'CRITICAL', location: { coordinates: { lat: 13.0827, lng: 80.275 } } },
      { id: 'r1', category: 'ROADS', status: 'IN_PROGRESS', priority: 'CRITICAL', location: { coordinates: { lat: 13.0827, lng: 80.275 } } },
      { id: 'r2', category: 'WATER', status: 'SUBMITTED', priority: 'MEDIUM', location: { coordinates: { lat: 13.0832, lng: 80.275 } } },
      { id: 'r3', category: 'ROADS', status: 'IN_PROGRESS', priority: 'HIGH', location: { coordinates: { lat: 13.15, lng: 80.275 } } }
    ];
    const issues = findIssuesAlongRoute(route, complaints, 250);
    assert.equal(issues.length, 2);
    assert.equal(issues[0].complaint.id, 'r1');
    assert.equal(issues[0].tier, 'VERIFIED_HAZARD');
    assert.equal(issues[1].complaint.id, 'r2');
    assert.equal(issues[1].tier, 'UNVERIFIED_REPORT');
    assert.equal(issues[1].verified, false);
    assert.equal(classifyRouteIssue({ status: 'RESOLVED' }).tier, 'RESOLVED');

    const badRoute = await fetchOsrmRoutes(null, null);
    assert.equal(badRoute.ok, false);
    assert.deepEqual(badRoute.routes, []);
  });

  test('Deep UI Inspection: responsive header, contrast, Tamil font, reduced motion, and auth touch-target repairs', () => {
    const indexCss = fs.readFileSync(path.resolve('src/index.css'), 'utf8');
    assert.ok(indexCss.includes('Noto Sans Tamil'));
    assert.ok(indexCss.includes('prefers-reduced-motion: reduce'));
    assert.ok(indexCss.includes(':focus-visible'));

    const publicLayout = fs.readFileSync(path.resolve('src/components/layout/PublicLayout.jsx'), 'utf8');
    assert.ok(publicLayout.includes('aria-expanded={mobileMenuOpen}'));
    assert.ok(publicLayout.includes('text-slate-300'));

    const landingPage = fs.readFileSync(path.resolve('src/pages/public/LandingPage.jsx'), 'utf8');
    assert.ok(landingPage.includes('!bg-white !text-[#151D26]'));
    assert.ok(landingPage.includes('whitespace-nowrap'));

    const mapComp = fs.readFileSync(path.resolve('src/components/common/TamilNaduOverviewMap.jsx'), 'utf8');
    assert.ok(mapComp.includes('bg-white dark:bg-[#111a2b]'));
    assert.ok(mapComp.includes('min-h-[32px]'));

    const publicMap = fs.readFileSync(path.resolve('src/pages/public/PublicMapPage.jsx'), 'utf8');
    assert.ok(publicMap.includes("replace(/_/g, ' ')"));
    assert.ok(publicMap.includes('min-w-0 flex-1 sm:flex-initial max-w-full'));

    const loginPage = fs.readFileSync(path.resolve('src/pages/public/LoginPage.jsx'), 'utf8');
    assert.ok(loginPage.includes('autoComplete="current-password"'));
    assert.ok(loginPage.includes('min-w-[36px] min-h-[36px]'));

    const registerPage = fs.readFileSync(path.resolve('src/pages/public/RegisterPage.jsx'), 'utf8');
    assert.ok(registerPage.includes('autoComplete="new-password"'));
    assert.ok(registerPage.includes('text-emerald-800'));

    const workerServiceSrc = fs.readFileSync(path.resolve('src/services/workerService.js'), 'utf8');
    assert.ok(workerServiceSrc.includes('activeSyncPromise'));

    const navSrc = fs.readFileSync(path.resolve('src/utils/civicNavigation.js'), 'utf8');
    assert.ok(navSrc.includes('export async function searchNominatimPlaces'));

    const navPanel = fs.readFileSync(path.resolve('src/components/common/CivicNavigationPanel.jsx'), 'utf8');
    assert.ok(navPanel.includes('LocationAutocompleteInput'));
    assert.ok(navPanel.includes('aria-autocomplete="list"'));

    const workerLayout = fs.readFileSync(path.resolve('src/components/layout/WorkerLayout.jsx'), 'utf8');
    assert.ok(workerLayout.includes('pathTaskMatch'));
    assert.ok(workerLayout.includes('disabled: !activeTaskId'));

    const sysSettings = fs.readFileSync(path.resolve('src/pages/admin/SystemSettingsPage.jsx'), 'utf8');
    assert.ok(sysSettings.includes('retryLoadSla'));

    const enJson = JSON.parse(fs.readFileSync(path.resolve('src/locales/en.json'), 'utf8'));
    const taJson = JSON.parse(fs.readFileSync(path.resolve('src/locales/ta.json'), 'utf8'));
    assert.ok(enJson.publicMap.routePlannerTitle);
    assert.ok(taJson.publicMap.routePlannerTitle);
  });

  test('Master Repair Regression: GIS search proxy, map popup details, Citizen map, Worker active task, and Password Reset', () => {
    const navSrc = fs.readFileSync(path.resolve('src/utils/civicNavigation.js'), 'utf8');
    assert.ok(navSrc.includes('/gis/search?q='));

    const navPanel = fs.readFileSync(path.resolve('src/components/common/CivicNavigationPanel.jsx'), 'utf8');
    assert.ok(navPanel.includes('setRetryNonce'));

    const mapComp = fs.readFileSync(path.resolve('src/components/common/TamilNaduOverviewMap.jsx'), 'utf8');
    assert.ok(mapComp.includes('resolveComplaintLatLng'));
    assert.ok(mapComp.includes('buildComplaintPopupElement'));
    assert.ok(mapComp.includes('view-detail'));

    const citizenDash = fs.readFileSync(path.resolve('src/pages/citizen/CitizenDashboard.jsx'), 'utf8');
    assert.ok(citizenDash.includes('TamilNaduOverviewMap'));
    assert.ok(citizenDash.includes('getPublicMapComplaints'));

    const workerLayout = fs.readFileSync(path.resolve('src/components/layout/WorkerLayout.jsx'), 'utf8');
    assert.ok(workerLayout.includes('civicfix_worker_active_task_'));
    assert.ok(workerLayout.includes("currentUser?.role === 'WORKER'"));

    const forgotPage = fs.readFileSync(path.resolve('src/pages/public/ForgotPasswordPage.jsx'), 'utf8');
    assert.ok(forgotPage.includes('cooldownSeconds'));

    const resetPage = fs.readFileSync(path.resolve('src/pages/public/ResetPasswordPage.jsx'), 'utf8');
    assert.ok(resetPage.includes('verifyPasswordResetCodeToken'));
  });

  test('Stage 2.5 Regression: Login-only Google Auth, no Google on RegisterPage, Citizen My Civic Map & Route Swap', () => {
    const regPage = fs.readFileSync(path.resolve('src/pages/public/RegisterPage.jsx'), 'utf8');
    assert.equal(regPage.includes('Continue with Google'), false);
    assert.equal(regPage.includes('handleGoogleSignInClick'), false);
    assert.equal(regPage.includes('accounts.google.com/gsi/client'), false);

    const fbAuth = fs.readFileSync(path.resolve('src/services/firebaseAuth.js'), 'utf8');
    assert.ok(fbAuth.includes('loginOnly: true'));
    assert.ok(fbAuth.includes('await firebaseSignOut(auth)'));

    const citizenLayout = fs.readFileSync(path.resolve('src/components/layout/CitizenLayout.jsx'), 'utf8');
    assert.ok(citizenLayout.includes("nav.myCivicMap"));
    assert.ok(citizenLayout.includes("/citizen/map"));

    const citizenDash = fs.readFileSync(path.resolve('src/pages/citizen/CitizenDashboard.jsx'), 'utf8');
    assert.ok(citizenDash.includes("setMapScope('MY')"));
    assert.ok(citizenDash.includes('Map location unavailable'));

    const citizenMap = fs.readFileSync(path.resolve('src/pages/citizen/CitizenIssueMapPage.jsx'), 'utf8');
    assert.ok(citizenMap.includes('CivicNavigationPanel'));

    const navPanel = fs.readFileSync(path.resolve('src/components/common/CivicNavigationPanel.jsx'), 'utf8');
    assert.ok(navPanel.includes('Swap start and destination'));
  });
});
