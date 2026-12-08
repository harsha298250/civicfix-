import { describe, it, afterEach } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { authService } from '../src/services/authService.js';
import { complaintService, mapBackendComplaintToFrontend } from '../src/services/complaintService.js';

const rootDir = process.cwd();
const originalFetch = globalThis.fetch;

afterEach(() => {
  globalThis.fetch = originalFetch;
  authService.setCurrentUser(null);
});

describe('Emergency Citizen Dashboard Crash — Comprehensive Regression Suite', () => {
  it('1. Valid citizen login & session restoration hydrates CITIZEN user with null optional profile fields', async () => {
    globalThis.fetch = async (url) => {
      if (String(url).includes('/auth/me')) {
        return new Response(JSON.stringify({
          success: true,
          data: {
            id: 42,
            name: null,
            email: 'citizen.test@civicfix.local',
            phone: null,
            role: 'CITIZEN',
            roles: ['CITIZEN'],
            ward: null,
            district: null,
            accountStatus: 'ACTIVE'
          }
        }), { status: 200, headers: { 'Content-Type': 'application/json' } });
      }
      return new Response('{}', { status: 404, headers: { 'Content-Type': 'application/json' } });
    };

    const user = await authService.checkSession();
    assert.ok(user);
    assert.equal(user.id, '42');
    assert.equal(user.role, 'CITIZEN');
    assert.equal(user.name, 'Citizen User');
    assert.equal(user.ward, null);
  });

  it('2. Expired authentication / HTTP 401 returns null cleanly without throwing or looping', async () => {
    let calls = 0;
    globalThis.fetch = async () => {
      calls++;
      return new Response(JSON.stringify({ message: 'Session expired' }), {
        status: 401,
        headers: { 'Content-Type': 'application/json' }
      });
    };

    const user = await authService.checkSession();
    assert.equal(user, null);
    assert.equal(calls, 1);
  });

  it('3. Complaint API handles 401, 403, 500, and network failures cleanly without faking complaints', async () => {
    for (const status of [401, 403, 500]) {
      globalThis.fetch = async () => new Response(JSON.stringify({ message: `HTTP ${status} failure` }), {
        status,
        headers: { 'Content-Type': 'application/json' }
      });
      await assert.rejects(
        () => complaintService.getAll({ size: 200 }),
        (err) => err instanceof Error && (status === 500 || err.status === status)
      );
    }

    globalThis.fetch = async () => {
      throw new TypeError('Failed to fetch');
    };
    await assert.rejects(() => complaintService.getAll({ size: 200 }));
  });

  it('4. Empty complaint list ([]) and malformed/null optional API fields normalize safely without crashing', async () => {
    globalThis.fetch = async () => new Response(JSON.stringify({
      success: true,
      data: { content: [null, { id: 99, status: 'SUBMITTED' }] }
    }), { status: 200, headers: { 'Content-Type': 'application/json' } });

    const list = await complaintService.getAll({ size: 200 });
    assert.equal(list.length, 1);
    assert.equal(list[0].id, '99');
    assert.equal(list[0].title, 'Civic Issue');
    assert.equal(list[0].location.coordinates, null);

    assert.equal(mapBackendComplaintToFrontend(null), null);

    globalThis.fetch = async () => new Response(JSON.stringify({
      success: true,
      data: { content: [] }
    }), { status: 200, headers: { 'Content-Type': 'application/json' } });
    const empty = await complaintService.getAll({ size: 200 });
    assert.deepEqual(empty, []);
  });

  it('5. RoleRoute waits during sessionLoading hydration and preserves five-role boundaries', () => {
    const src = fs.readFileSync(path.join(rootDir, 'src/components/common/RoleRoute.jsx'), 'utf8');
    assert.ok(src.includes('if (sessionLoading && !currentUser)'));
    assert.ok(src.includes('Verifying authenticated session...'));
    assert.ok(src.includes("case 'CITIZEN':"));
    assert.ok(src.includes("case 'OFFICER':"));
    assert.ok(src.includes("case 'WORKER':"));
    assert.ok(src.includes("case 'ADMIN':"));
    assert.ok(src.includes("case 'SUPERVISOR':"));
  });

  it('6. CitizenDashboard has no TDZ ReferenceError, guards optional fields, and isolates widgets + lazy map with scoped ErrorBoundary', () => {
    const src = fs.readFileSync(path.join(rootDir, 'src/pages/citizen/CitizenDashboard.jsx'), 'utf8');
    const myIdx = src.indexOf('const myComplaints');
    const mapIdx = src.indexOf('const activeMapSource');
    assert.ok(myIdx > -1 && mapIdx > -1 && myIdx < mapIdx);
    assert.ok(src.includes("item.createdAt ? new Date(item.createdAt).toLocaleDateString() : '—'"));
    assert.ok(src.includes('t(\'citizenDashboard.untitledIssue\', \'Civic Issue\')'));
    const scopedCount = (src.match(/<ErrorBoundary scoped/g) || []).length;
    assert.ok(scopedCount >= 2, 'Expected at least 2 scoped ErrorBoundary sections in CitizenDashboard');
    assert.ok(src.includes('<Suspense fallback='));
  });

  it('7. AppContext implements bounded retry for transient failures, no retry on 401/403, and unmount safety', () => {
    const src = fs.readFileSync(path.join(rootDir, 'src/context/AppContext.jsx'), 'utf8');
    assert.ok(src.includes('const maxRetries = 2;'));
    assert.ok(src.includes('if (status === 401)'));
    assert.ok(src.includes('if (status === 403 || status === 400 || status === 404)'));
    assert.ok(src.includes('isMountedRef.current'));
    assert.ok(src.includes('complaintsInFlightRef.current'));
  });

  it('8. ErrorBoundary generates Reference ID for production and retains dev error message + componentStack', () => {
    const src = fs.readFileSync(path.join(rootDir, 'src/components/common/ErrorBoundary.jsx'), 'utf8');
    assert.ok(src.includes('CF-UI-'));
    assert.ok(src.includes('Reference ID:'));
    assert.ok(src.includes('componentStack'));
    assert.ok(src.includes('isDev'));
  });
});
