import { describe, it } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { findIssuesAlongRoute } from '../src/utils/civicNavigation.js';

const rootDir = process.cwd();

describe('Stage 2.6 — Citizen Dashboard, Map Visibility, Performance & ARD Regression Suite', () => {
  it('1. CitizenDashboard declares myComplaints before activeMapSource (no TDZ ReferenceError) and wraps sections in scoped ErrorBoundaries', () => {
    const src = fs.readFileSync(path.join(rootDir, 'src/pages/citizen/CitizenDashboard.jsx'), 'utf8');
    const myDeclIdx = src.indexOf('const myComplaints');
    const mapSourceIdx = src.indexOf('const activeMapSource');
    assert.ok(myDeclIdx > -1);
    assert.ok(mapSourceIdx > -1);
    assert.ok(myDeclIdx < mapSourceIdx);
    assert.ok(src.includes('<ErrorBoundary scoped'));
    assert.ok(src.includes("String(c.title || '').toLowerCase()"));
    assert.ok(src.includes("String(c.id || '').toLowerCase()"));
  });

  it('2. AppContext deduplicates in-flight complaint fetches, guards unmount state, and never retries 401/403', () => {
    const src = fs.readFileSync(path.join(rootDir, 'src/context/AppContext.jsx'), 'utf8');
    assert.ok(src.includes('complaintsInFlightRef'));
    assert.ok(src.includes('isMountedRef'));
    assert.ok(src.includes('if (status === 401)'));
    assert.ok(src.includes('if (status === 403 || status === 400 || status === 404)'));
    assert.ok(src.includes('complaintService.getAll({ size: 200 })'));
  });

  it('3. CitizenIssueMapPage supports PUBLIC community default and MY personal complaints filter', () => {
    const src = fs.readFileSync(path.join(rootDir, 'src/pages/citizen/CitizenIssueMapPage.jsx'), 'utf8');
    assert.ok(src.includes("useState('PUBLIC')"));
    assert.ok(src.includes('getCitizenComplaints'));
    assert.ok(src.includes('getPublicMapComplaints'));
    assert.ok(src.includes('Coordinates suppressed (Privacy protected)'));
    assert.ok(src.includes('hasValidCoordinates'));
  });

  it('4. CivicNavigationPanel renders durationMin fallback and findIssuesAlongRoute excludes suppressed coords while matching valid coords within 250m', () => {
    const panelSrc = fs.readFileSync(path.join(rootDir, 'src/components/common/CivicNavigationPanel.jsx'), 'utf8');
    assert.ok(panelSrc.includes('r.durationMin ?? r.durationMinutes'));

    const route = [
      [13.0827, 80.2707],
      [13.0400, 80.2337]
    ];
    const complaints = [
      {
        id: '101',
        category: 'ROADS',
        status: 'SUBMITTED',
        locationSuppressed: false,
        location: { coordinates: { lat: 13.0827, lng: 80.2707 } }
      },
      {
        id: '102',
        category: 'GARBAGE',
        status: 'SUBMITTED',
        locationSuppressed: true,
        location: { coordinates: { lat: 13.0827, lng: 80.2707 } }
      },
      {
        id: '103',
        category: 'PARKS',
        status: 'RESOLVED',
        locationSuppressed: false,
        location: { coordinates: { lat: 11.0168, lng: 76.9558 } }
      }
    ];
    const matched = findIssuesAlongRoute(route, complaints, 250);
    assert.deepEqual(matched.map((m) => m.complaint.id), ['101']);
    assert.equal(matched[0].distanceMeters, 0);
  });

  it('5. Performance & ARD: apiClient avoids eager Firebase import, LandingPage is eager, modulePreload skips vendor-firebase/leaflet, and ard.json is valid JSON', () => {
    const apiClientSrc = fs.readFileSync(path.join(rootDir, 'src/services/apiClient.js'), 'utf8');
    assert.ok(!apiClientSrc.includes("from './firebaseConfig"));

    const appSrc = fs.readFileSync(path.join(rootDir, 'src/App.jsx'), 'utf8');
    assert.ok(appSrc.includes("import { LandingPage } from './pages/public/LandingPage'"));

    const viteCfg = fs.readFileSync(path.join(rootDir, 'vite.config.js'), 'utf8');
    assert.ok(viteCfg.includes('modulePreload'));
    assert.ok(viteCfg.includes('vendor-firebase'));
    assert.ok(viteCfg.includes('vendor-leaflet'));

    const ardPath = path.join(rootDir, 'public/.well-known/ard.json');
    assert.ok(fs.existsSync(ardPath));
    const ardJson = JSON.parse(fs.readFileSync(ardPath, 'utf8'));
    assert.equal(ardJson.name, 'CivicFix');
    assert.ok(Array.isArray(ardJson.entries));

    const renderYaml = fs.readFileSync(path.join(rootDir, 'render.yaml'), 'utf8');
    assert.ok(renderYaml.includes('/fonts/*'));
    assert.ok(renderYaml.includes('/.well-known/ard.json'));
  });
});
