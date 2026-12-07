import { hasValidCoordinates } from '../services/complaintService.js';

const EARTH_RADIUS_M = 6371000;
const toRad = (deg) => (deg * Math.PI) / 180;

export function haversineMeters(lat1, lng1, lat2, lng2) {
  const dLat = toRad(lat2 - lat1);
  const dLng = toRad(lng2 - lng1);
  const a =
    Math.sin(dLat / 2) * Math.sin(dLat / 2) +
    Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
  return 2 * EARTH_RADIUS_M * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
}

/**
 * Computes minimum distance in meters from point P(lat, lng) to line segment AB.
 */
export function pointToSegmentDistanceMeters(lat, lng, latA, lngA, latB, lngB) {
  const cosLat = Math.cos(toRad(lat));
  const px = lng * cosLat * 111320;
  const py = lat * 110540;
  const ax = lngA * cosLat * 111320;
  const ay = latA * 110540;
  const bx = lngB * cosLat * 111320;
  const by = latB * 110540;

  const dx = bx - ax;
  const dy = by - ay;
  const lenSq = dx * dx + dy * dy;
  if (lenSq === 0) {
    return Math.hypot(px - ax, py - ay);
  }
  const t = Math.max(0, Math.min(1, ((px - ax) * dx + (py - ay) * dy) / lenSq));
  const projX = ax + t * dx;
  const projY = ay + t * dy;
  return Math.hypot(px - projX, py - projY);
}

/**
 * Classifies a complaint's verification status along a civic route without
 * overclaiming unverified road closures.
 */
export function classifyRouteIssue(complaint) {
  const status = String(complaint?.status || 'SUBMITTED').toUpperCase();
  const priority = String(complaint?.priority || 'MEDIUM').toUpperCase();
  const category = String(complaint?.category || complaint?.categoryId || '').toUpperCase();

  if (['RESOLVED', 'CLOSED', 'PENDING_CITIZEN_CONFIRMATION', 'RESOLUTION_SUBMITTED'].includes(status)) {
    return { tier: 'RESOLVED', label: 'Resolved / Pending Sign-Off', verified: true };
  }
  if (status === 'SUBMITTED') {
    return { tier: 'UNVERIFIED_REPORT', label: 'Unverified Report', verified: false };
  }
  if (
    priority === 'CRITICAL' &&
    ['UNDER_REVIEW', 'ASSIGNED', 'IN_PROGRESS', 'ESCALATED'].includes(status) &&
    (category.includes('ROAD') || category.includes('TRANSPORT') || category.includes('TRAFFIC'))
  ) {
    return { tier: 'VERIFIED_HAZARD', label: 'Verified Road Hazard', verified: true };
  }
  return { tier: 'VERIFIED_ACTIVE', label: 'Confirmed Active Issue', verified: true };
}

/**
 * Finds and deduplicates authorized complaints within `maxDistanceMeters` of a route polyline.
 */
export function findIssuesAlongRoute(routeLatLngs, complaints, maxDistanceMeters = 250) {
  if (!Array.isArray(routeLatLngs) || routeLatLngs.length < 2 || !Array.isArray(complaints)) {
    return [];
  }

  const seen = new Set();
  const results = [];

  for (const c of complaints) {
    if (!c || c.locationSuppressed || !hasValidCoordinates(c.location?.coordinates)) continue;
    const idKey = String(c.id || c.referenceId || '');
    if (idKey && seen.has(idKey)) continue;

    const lat = Number(c.location.coordinates.lat);
    const lng = Number(c.location.coordinates.lng);

    let minDist = Infinity;
    for (let i = 0; i < routeLatLngs.length - 1; i++) {
      const [latA, lngA] = routeLatLngs[i];
      const [latB, lngB] = routeLatLngs[i + 1];
      const d = pointToSegmentDistanceMeters(lat, lng, latA, lngA, latB, lngB);
      if (d < minDist) minDist = d;
    }

    if (minDist <= maxDistanceMeters) {
      if (idKey) seen.add(idKey);
      const classification = classifyRouteIssue(c);
      results.push({
        complaint: c,
        distanceMeters: Math.round(minDist),
        nearOrIntersecting: minDist <= 50 ? 'On Route' : 'Nearby',
        ...classification
      });
    }
  }

  return results.sort((a, b) => a.distanceMeters - b.distanceMeters);
}

/**
 * Searches OpenStreetMap Nominatim via the CivicFix Spring Boot GIS proxy (`/api/gis/search`).
 * Preserves AbortController stale-request cancellation, Tamil Nadu bias, and clean error reporting.
 */
export async function searchNominatimPlaces(query, signal) {
  const trimmed = String(query || '').trim();
  if (trimmed.length < 2) {
    return { ok: true, results: [] };
  }
  const apiBase = (
    (typeof import.meta !== 'undefined' && import.meta.env?.VITE_API_BASE_URL) ||
    '/api'
  ).replace(/\/+$/, '');
  const url = `${apiBase}/gis/search?q=${encodeURIComponent(trimmed)}`;
  try {
    const resp = await fetch(url, {
      signal,
      headers: { Accept: 'application/json' }
    });
    if (!resp.ok) {
      return { ok: false, results: [], error: `Location suggestions unavailable (HTTP ${resp.status}).` };
    }
    const payload = await resp.json();
    const raw = Array.isArray(payload?.data) ? payload.data : (Array.isArray(payload) ? payload : []);
    const results = raw
      .map((item, idx) => {
        const lat = Number(item?.lat);
        const lng = Number(item?.lng ?? item?.lon);
        if (!Number.isFinite(lat) || !Number.isFinite(lng)) return null;
        const addr = item.address || {};
        const primaryName =
          item.name ||
          addr.suburb ||
          addr.neighbourhood ||
          addr.road ||
          addr.city ||
          addr.town ||
          addr.village ||
          String(item.displayName || item.display_name || '').split(',')[0];
        const locality =
          item.locality ||
          [
            addr.suburb || addr.neighbourhood,
            addr.city || addr.town || addr.village || addr.state_district,
            addr.state
          ]
            .filter(Boolean)
            .join(', ') ||
          item.displayName ||
          item.display_name ||
          primaryName;
        return {
          id: String(item.id || item.place_id || idx),
          name: primaryName,
          locality,
          displayName: item.displayName || item.display_name || primaryName,
          lat,
          lng
        };
      })
      .filter(Boolean);
    return { ok: true, results };
  } catch (err) {
    if (err?.name === 'AbortError') {
      return { ok: false, aborted: true, results: [] };
    }
    return { ok: false, results: [], error: 'Unable to fetch location suggestions right now.' };
  }
}

/**
 * Queries OSRM routing engine for driving routes between start and destination coordinates.
 * Never fabricates routes if OSRM is unavailable or fails.
 */
export async function fetchOsrmRoutes(startCoords, endCoords, baseUrl) {
  if (!startCoords?.lat || !startCoords?.lng || !endCoords?.lat || !endCoords?.lng) {
    return { ok: false, error: 'Valid start and destination coordinates are required.', routes: [] };
  }

  const osrmBase = (
    baseUrl ||
    (typeof import.meta !== 'undefined' && import.meta.env?.VITE_OSRM_BASE_URL) ||
    'https://router.project-osrm.org'
  ).replace(/\/+$/, '');

  const url = `${osrmBase}/route/v1/driving/${startCoords.lng},${startCoords.lat};${endCoords.lng},${endCoords.lat}?overview=full&geometries=geojson&alternatives=true`;

  try {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), 12000);
    const resp = await fetch(url, { signal: controller.signal });
    clearTimeout(timer);

    if (!resp.ok) {
      return { ok: false, error: `Routing service returned HTTP ${resp.status}.`, routes: [] };
    }
    const data = await resp.json();
    if (data?.code !== 'Ok' || !Array.isArray(data.routes) || data.routes.length === 0) {
      return { ok: false, error: data?.message || 'No drivable route found between selected points.', routes: [] };
    }

    const routes = data.routes.map((r, idx) => ({
      id: `route-${idx}`,
      label: idx === 0 ? 'Recommended Route' : `Alternative ${idx}`,
      distanceKm: Math.round((r.distance / 1000) * 10) / 10,
      durationMin: Math.max(1, Math.round(r.duration / 60)),
      latLngs: (r.geometry?.coordinates || []).map(([lng, lat]) => [lat, lng])
    }));

    return { ok: true, error: null, routes };
  } catch (err) {
    return {
      ok: false,
      error: err?.name === 'AbortError'
        ? 'Routing service timed out. Please try again.'
        : 'Routing service is temporarily unavailable.',
      routes: []
    };
  }
}
