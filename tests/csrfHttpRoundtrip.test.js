import { describe, it, beforeEach, afterEach } from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import { apiRequest } from '../src/services/apiClient.js';

describe('Gate 4 Task 04 — Real Local HTTP CSRF Recovery & Retry Integration', () => {
  const originalDocument = globalThis.document;
  let server;
  let baseUrl;
  let cookieJar = '';

  function setCookieFromHeader(setCookieHeader) {
    if (!setCookieHeader) return;
    const list = Array.isArray(setCookieHeader) ? setCookieHeader : [setCookieHeader];
    const parts = list.map((h) => h.split(';')[0]).join('; ');
    cookieJar = parts;
    globalThis.document = { cookie: cookieJar };
  }

  afterEach(async () => {
    globalThis.document = originalDocument;
    if (server) {
      await new Promise((resolve) => server.close(resolve));
      server = null;
    }
  });

  beforeEach(() => {
    cookieJar = 'XSRF-TOKEN=expired-token-000';
    globalThis.document = { cookie: cookieJar };
  });

  it('4 & 5 & 8: Expired CSRF triggers one GET /api/auth/csrf refresh, replays method/body/headers once, and succeeds', async () => {
    const requests = [];
    const expectedToken = 'fresh-csrf-token-abc123';

    server = http.createServer((req, res) => {
      let body = '';
      req.on('data', (chunk) => { body += chunk; });
      req.on('end', () => {
        requests.push({
          method: req.method,
          url: req.url,
          xsrfHeader: req.headers['x-xsrf-token'],
          customHeader: req.headers['x-correlation-trace'],
          contentType: req.headers['content-type'],
          body
        });

        if (req.method === 'GET' && req.url === '/api/auth/csrf') {
          setCookieFromHeader(`XSRF-TOKEN=${expectedToken}; Path=/`);
          res.writeHead(200, {
            'Content-Type': 'application/json',
            'Set-Cookie': `XSRF-TOKEN=${expectedToken}; Path=/`
          });
          res.end(JSON.stringify({ success: true, data: { token: expectedToken } }));
          return;
        }

        if (req.method === 'PATCH' && req.url === '/api/complaints/cmp-42/priority') {
          if (req.headers['x-xsrf-token'] !== expectedToken) {
            res.writeHead(403, { 'Content-Type': 'application/json' });
            res.end(JSON.stringify({
              status: 403,
              error: 'Forbidden',
              message: 'Security token validation failed. Please refresh the page and try again.'
            }));
            return;
          }
          res.writeHead(200, { 'Content-Type': 'application/json' });
          res.end(JSON.stringify({ success: true, data: { id: 'cmp-42', priority: 'HIGH' } }));
          return;
        }

        res.writeHead(404, { 'Content-Type': 'application/json' });
        res.end(JSON.stringify({ status: 404 }));
      });
    });

    await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
    const { port } = server.address();
    baseUrl = `http://127.0.0.1:${port}`;

    const result = await apiRequest(`${baseUrl}/api/complaints/cmp-42/priority`, {
      method: 'PATCH',
      headers: { 'X-Correlation-Trace': 'trace-preserve-001' },
      body: { priority: 'HIGH', reason: 'Critical hazard', version: 2 }
    });

    assert.equal(result.success, true);
    assert.equal(result.data.priority, 'HIGH');
    assert.equal(requests.length, 3, 'Expected: 1 rejected PATCH, 1 GET /api/auth/csrf, 1 replayed PATCH');

    assert.equal(requests[0].method, 'PATCH');
    assert.equal(requests[0].xsrfHeader, 'expired-token-000');

    assert.equal(requests[1].method, 'GET');
    assert.equal(requests[1].url, '/api/auth/csrf');

    assert.equal(requests[2].method, 'PATCH');
    assert.equal(requests[2].url, '/api/complaints/cmp-42/priority');
    assert.equal(requests[2].xsrfHeader, expectedToken);
    assert.equal(requests[2].customHeader, 'trace-preserve-001');
    assert.equal(requests[2].contentType, 'application/json');
    assert.deepEqual(JSON.parse(requests[2].body), { priority: 'HIGH', reason: 'Critical hazard', version: 2 });
  });

  it('6: Failed CSRF refresh stops after single retry without infinite loop', async () => {
    const requests = [];

    server = http.createServer((req, res) => {
      req.resume();
      req.on('end', () => {
        requests.push(`${req.method} ${req.url}`);
        if (req.url === '/api/auth/csrf') {
          res.writeHead(500, { 'Content-Type': 'application/json' });
          res.end(JSON.stringify({ status: 500 }));
          return;
        }
        res.writeHead(403, { 'Content-Type': 'application/json' });
        res.end(JSON.stringify({ status: 403, message: 'Security token validation failed.' }));
      });
    });

    await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
    const { port } = server.address();
    baseUrl = `http://127.0.0.1:${port}`;

    await assert.rejects(
      () => apiRequest(`${baseUrl}/api/complaints`, { method: 'POST', body: { title: 'Test' } }),
      (err) => err.status === 403
    );

    assert.deepEqual(requests, [
      'POST /api/complaints',
      'GET /api/auth/csrf',
      'POST /api/complaints'
    ]);
  });

  it('7: RBAC 403 over HTTP never triggers GET /api/auth/csrf refresh', async () => {
    const requests = [];

    server = http.createServer((req, res) => {
      req.resume();
      req.on('end', () => {
        requests.push(`${req.method} ${req.url}`);
        res.writeHead(403, { 'Content-Type': 'application/json' });
        res.end(JSON.stringify({
          status: 403,
          error: 'Forbidden',
          message: 'Access Denied: Your assigned role does not have authorization for this action.'
        }));
      });
    });

    await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
    const { port } = server.address();
    baseUrl = `http://127.0.0.1:${port}`;

    await assert.rejects(
      () => apiRequest(`${baseUrl}/api/admin/users`, { method: 'POST', body: {} }),
      (err) => err.status === 403 && err.message.includes('Access Denied')
    );

    assert.deepEqual(requests, ['POST /api/admin/users']);
  });
});
