import { describe, test } from 'node:test';
import assert from 'node:assert/strict';
import { computeDensityHotspots } from '../src/utils/gisHeatmap.js';
import { clusterComplaints } from '../src/utils/gisClustering.js';
import { findIssuesAlongRoute, pointToSegmentDistanceMeters } from '../src/utils/civicNavigation.js';

describe('Stage 2 Performance & GIS Benchmark Verification', () => {
  test('GIS clustering, heatmap, and 250m route matching complete within performance budget on 1,000 points', () => {
    const sample = Array.from({ length: 1000 }, (_, i) => ({
      id: `bench-${i}`,
      category: i % 2 === 0 ? 'ROADS' : 'WATER',
      status: i % 5 === 0 ? 'RESOLVED' : 'IN_PROGRESS',
      priority: i % 3 === 0 ? 'CRITICAL' : 'MEDIUM',
      count: (i % 4) + 1,
      location: {
        coordinates: {
          lat: 13.05 + (i % 50) * 0.001,
          lng: 80.22 + Math.floor(i / 50) * 0.001
        }
      }
    }));

    const t0 = performance.now();
    const hotspots = computeDensityHotspots(sample, 0.004);
    const tHotspot = performance.now() - t0;

    const t1 = performance.now();
    const clustered = clusterComplaints(sample, 13, 50);
    const tCluster = performance.now() - t1;

    const route = [
      [13.05, 80.22],
      [13.08, 80.25],
      [13.10, 80.27]
    ];
    const t2 = performance.now();
    const corridorIssues = findIssuesAlongRoute(route, sample, 250);
    const tRoute = performance.now() - t2;

    console.log(`[BENCHMARK] 1,000 complaints -> Heatmap: ${tHotspot.toFixed(2)}ms | Clustering: ${tCluster.toFixed(2)}ms | Route Corridor: ${tRoute.toFixed(2)}ms | Corridor Matches: ${corridorIssues.length}`);

    assert.ok(hotspots.length > 0);
    assert.ok(clustered.length > 0);
    assert.ok(corridorIssues.length > 0);
    assert.ok(tHotspot < 500, `Heatmap exceeded 500ms budget: ${tHotspot}`);
    assert.ok(tCluster < 500, `Clustering exceeded 500ms budget: ${tCluster}`);
    assert.ok(tRoute < 500, `Route matching exceeded 500ms budget: ${tRoute}`);
    assert.ok(pointToSegmentDistanceMeters(13.05, 80.22, 13.05, 80.22, 13.08, 80.25) < 1);
  });
});
