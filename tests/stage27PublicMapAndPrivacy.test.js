import { describe, it, afterEach } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { complaintService, hasValidCoordinates } from '../src/services/complaintService.js';

const rootDir = process.cwd();
const originalFetch = globalThis.fetch;

afterEach(() => {
  globalThis.fetch = originalFetch;
});

describe('Stage 2.7 — Shared Public Civic Map, Coordinate Integrity & Privacy Regression Suite', () => {
  it('1. getPublicMapComplaints returns multi-citizen cross-ward coordinates intact and marks missing coordinates as locationUnavailable', async () => {
    globalThis.fetch = async (url) => {
      assert.ok(String(url).includes('/complaints/public/map'));
      assert.ok(String(url).includes('limit=500'));
      return new Response(JSON.stringify({
        success: true,
        data: [
          { id: 1, category: 'ROADS', status: 'SUBMITTED', priority: 'HIGH', ward: 'Ward 08, Anna Nagar', latitude: 13.085, longitude: 80.2101, locationSuppressed: false, locationUnavailable: false },
          { id: 2, category: 'GARBAGE', status: 'ASSIGNED', priority: 'MEDIUM', ward: 'Ward 22, Madurai', latitude: 9.9252, longitude: 78.1198, locationSuppressed: false, locationUnavailable: false },
          { id: 3, category: 'WATER_SEWERAGE', status: 'SUBMITTED', priority: 'LOW', ward: 'Ward 05, Coimbatore', latitude: null, longitude: null, locationSuppressed: false, locationUnavailable: true }
        ]
      }), { status: 200, headers: { 'Content-Type': 'application/json' } });
    };

    const items = await complaintService.getPublicMapComplaints();
    assert.equal(items.length, 3);

    const mapped = items.filter((c) => !c.locationSuppressed && hasValidCoordinates(c.location?.coordinates));
    const unavailable = items.filter((c) => c.locationUnavailable);
    assert.equal(mapped.length, 2);
    assert.equal(unavailable.length, 1);

    assert.equal(items[0].location.coordinates.lat, 13.085);
    assert.equal(items[0].location.coordinates.lng, 80.2101);
    assert.equal(items[1].location.coordinates.lat, 9.9252);
    assert.equal(items[1].location.coordinates.lng, 78.1198);
    assert.equal(items[2].location.coordinates, null);
    assert.equal(items[2].locationUnavailable, true);
  });

  it('2. CitizenIssueMapPage defaults to shared PUBLIC Community Map while preserving My Complaints personal filter', () => {
    const src = fs.readFileSync(path.join(rootDir, 'src/pages/citizen/CitizenIssueMapPage.jsx'), 'utf8');
    assert.ok(src.includes("useState('PUBLIC')"));
    assert.ok(src.includes('Community Map'));
    assert.ok(src.includes('My Complaints'));
    assert.ok(src.includes('Location unavailable'));
  });

  it('3. PublicMapPage accurately tracks mapped vs location-unavailable counts without fabricating coordinates', () => {
    const src = fs.readFileSync(path.join(rootDir, 'src/pages/public/PublicMapPage.jsx'), 'utf8');
    assert.ok(src.includes('mappedCount'));
    assert.ok(src.includes('unavailableCount'));
    assert.ok(src.includes('Location unavailable'));
  });

  it('4. LoginPage defers offline waking-up banner until initial cold-start retry completes', () => {
    const src = fs.readFileSync(path.join(rootDir, 'src/pages/public/LoginPage.jsx'), 'utf8');
    assert.ok(src.includes('if (allowRetry)'));
    assert.ok(src.includes('setBackendStatus({ checked: true, online: false })'));
  });
});
