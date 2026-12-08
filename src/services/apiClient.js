/**
 * CivicFix AI — Centralized Backend API Client Adapter
 * 
 * Supports:
 * - Configurable backend base URL (VITE_API_BASE_URL)
 * - Cookie-based session authentication with credentials: 'include'
 * - Automatic CSRF token extraction from XSRF-TOKEN cookie -> X-XSRF-TOKEN header
 * - Unified error handling, JSON serialization, and unauthorized status dispatch
 * - Backward-compatible fallback toggle for seamless Sprint transition
 */

export const getApiBaseUrl = () => {
  let envUrl = '';
  if (typeof import.meta !== 'undefined' && import.meta.env && import.meta.env.VITE_API_BASE_URL) {
    envUrl = import.meta.env.VITE_API_BASE_URL.trim();
  } else if (typeof process !== 'undefined' && process.env && process.env.VITE_API_BASE_URL) {
    envUrl = process.env.VITE_API_BASE_URL.trim();
  }

  if (typeof window !== 'undefined' && window.location) {
    return envUrl || '/api';
  }
  return envUrl || 'http://localhost:8080/api';
};

export const API_BASE_URL = getApiBaseUrl();

/**
 * Extracts a cookie value by name from document.cookie
 */
let cachedCsrfToken = null;

export const getCookie = (name) => {
  if (typeof document === 'undefined') return null;
  const match = document.cookie.match(new RegExp('(^|;\\s*)(' + name + ')=([^;]*)'));
  return match ? decodeURIComponent(match[3]) : null;
};

/**
 * Core HTTP Request Wrapper
 */
export async function apiRequest(endpoint, options = {}, isRetry = false) {
  const baseUrl = getApiBaseUrl();
  let url;
  if (endpoint.startsWith('http://') || endpoint.startsWith('https://')) {
    url = endpoint;
  } else if (baseUrl.startsWith('http://') || baseUrl.startsWith('https://')) {
    const normalizedBase = baseUrl.replace(/\/+$/, '');
    const cleanEndpoint = endpoint.startsWith('/') ? endpoint : `/${endpoint}`;
    if (!normalizedBase.endsWith('/api') && !cleanEndpoint.startsWith('/api/')) {
      url = `${normalizedBase}/api${cleanEndpoint}`;
    } else {
      url = `${normalizedBase}${cleanEndpoint}`;
    }
  } else if (typeof window !== 'undefined' && window.location) {
    url = `${baseUrl}${endpoint.startsWith('/') ? '' : '/'}${endpoint}`;
  } else {
    url = `http://localhost:8080${baseUrl.startsWith('/') ? '' : '/'}${baseUrl}${endpoint.startsWith('/') ? '' : '/'}${endpoint}`;
  }

  const headers = {
    'Accept': 'application/json',
    ...(options.headers || {})
  };

  // Attach Firebase Bearer token if Firebase Auth has already been initialized with an active user
  const firebaseAuth = typeof window !== 'undefined' ? window.__civicfixFirebaseAuth : null;
  if (!headers['Authorization'] && firebaseAuth && firebaseAuth.currentUser) {
    try {
      const idToken = await firebaseAuth.currentUser.getIdToken();
      if (idToken) {
        headers['Authorization'] = `Bearer ${idToken}`;
      }
    } catch (e) {
      // Non-fatal if token cannot be fetched
    }
  }

  // Mutating requests automatically attach Spring Security X-XSRF-TOKEN header
  const method = (options.method || 'GET').toUpperCase();
  if (['POST', 'PUT', 'PATCH', 'DELETE'].includes(method)) {
    if (!headers['Content-Type'] && !(options.body instanceof FormData)) {
      headers['Content-Type'] = 'application/json';
    }
    const csrfToken = getCookie('XSRF-TOKEN') || cachedCsrfToken;
    if (csrfToken) {
      headers['X-XSRF-TOKEN'] = csrfToken;
    }
  }

  const timeoutMs = options.timeout || 25000;
  const controller = new AbortController();
  const timeoutId = setTimeout(() => controller.abort(), timeoutMs);

  const config = {
    ...options,
    method,
    headers,
    signal: options.signal || controller.signal,
    credentials: 'include' // Transmit and store CIVICFIX_SESSION and XSRF-TOKEN cookies
  };

  if (options.body && typeof options.body === 'object' && !(options.body instanceof FormData)) {
    config.body = JSON.stringify(options.body);
  }

  try {
    const response = await fetch(url, config);

    // Parse JSON response body if present
    const contentType = response.headers.get('content-type');
    let data = null;
    if (contentType && contentType.includes('application/json')) {
      data = await response.json();
      if (endpoint.includes('/auth/csrf') && data?.data?.token) {
        cachedCsrfToken = data.data.token;
      }
    }

    if (!response.ok) {
      // Safe CSRF refresh retry on long idle sessions (GAP-05)
      if (!isRetry && ['POST', 'PUT', 'PATCH', 'DELETE'].includes(method) && response.status === 403) {
        const isCsrfFailure =
          data?.message?.toLowerCase().includes('token validation') ||
          data?.message?.toLowerCase().includes('csrf') ||
          data?.message?.toLowerCase().includes('security token');

        if (isCsrfFailure) {
          try {
            // Re-seed CSRF token via dedicated un-ignored GET /api/auth/csrf endpoint (PH7-SEC-01)
            const csrfUrl = url.includes('/api/') ? url.split('/api/')[0] + '/api/auth/csrf' : '/api/auth/csrf';
            const csrfResp = await fetch(csrfUrl, { method: 'GET', credentials: 'include' });
            if (csrfResp.ok) {
              const csrfData = await csrfResp.json().catch(() => null);
              if (csrfData?.data?.token) {
                cachedCsrfToken = csrfData.data.token;
              }
            }
            return await apiRequest(endpoint, options, true);
          } catch (retryErr) {
            // If recovery fails, fall through to standard error handling
          }
        }
      }

      const retryAfter = response.headers ? (response.headers.get('Retry-After') || response.headers.get('retry-after')) : null;
      let errorMessage = data?.message || data?.error || `HTTP ${response.status}: Request failed`;
      if (response.status === 429) {
        const seconds = retryAfter || data?.retryAfterSeconds;
        errorMessage = seconds
          ? `Too many requests. Please wait ${seconds} seconds before trying again.`
          : (data?.message || 'Too many requests. Please slow down and try again shortly.');
      } else if (response.status === 401) {
        errorMessage = data?.message || 'Full authentication is required to access this municipal resource.';
      } else if (response.status === 400 && data?.validationErrors && typeof data.validationErrors === 'object') {
        const fieldMsgs = Object.values(data.validationErrors).filter(Boolean);
        if (fieldMsgs.length > 0) {
          errorMessage = fieldMsgs.join('. ');
        }
      }
      const error = new Error(errorMessage);
      error.status = response.status;
      error.retryAfter = retryAfter ? parseInt(retryAfter, 10) : (data?.retryAfterSeconds || null);
      error.data = data;
      error.validationErrors = data?.validationErrors || null;
      throw error;
    }

    return data;
  } catch (err) {
    if (err.name === 'AbortError') {
      const timeoutErr = new Error(`Request timed out after ${Math.round(timeoutMs / 1000)} seconds. Please check your network connection and try again.`);
      timeoutErr.status = 408;
      throw timeoutErr;
    }
    if (
      err.name === 'TypeError' ||
      err.code === 'ECONNREFUSED' ||
      (err.message && (err.message.includes('fetch') || err.message.includes('Failed to parse URL')))
    ) {
      const connErr = new Error(`Cannot connect to CivicFix backend at ${url}. Ensure Spring Boot is running.`);
      connErr.status = 0;
      throw connErr;
    }
    throw err;
  } finally {
    clearTimeout(timeoutId);
  }
}

/**
 * Backend API Client Modules
 */
export const apiClient = {
  // Health
  checkHealth: () => apiRequest('/health', { timeout: 45000 }),

  // Auth Endpoints
  auth: {
    register: (payload) => apiRequest('/auth/register', { method: 'POST', body: payload }),
    login: (identifier, password, rememberMe = false) =>
      apiRequest('/auth/login', { method: 'POST', body: { identifier, password, rememberMe }, timeout: 45000 }),
    loginWithGoogle: (payload) => apiRequest('/auth/google', { method: 'POST', body: payload, timeout: 45000 }),
    verifyEmail: (token) => apiRequest('/auth/verify-email', { method: 'POST', body: { token } }),
    resendVerification: (email) => apiRequest('/auth/resend-verification', { method: 'POST', body: { email } }),
    logout: () => apiRequest('/auth/logout', { method: 'POST' }),
    getCurrentUser: () => apiRequest('/auth/me', { timeout: 45000 }),
    forgotPassword: (email) => apiRequest('/auth/forgot-password', { method: 'POST', body: { email } }),
    resetPassword: (payload) => apiRequest('/auth/reset-password', { method: 'POST', body: payload }),
    verifyStaffActivation: (token) => apiRequest('/auth/staff-activation/verify', { method: 'POST', body: { token } }),
    activateStaff: (payload) => apiRequest('/auth/staff-activation/activate', { method: 'POST', body: payload }),
    createFirebaseSession: (idToken, metadata = {}) =>
      apiRequest('/auth/firebase/session', {
        method: 'POST',
        body: { idToken, ...metadata },
        timeout: 45000
      })
  },

  // Complaint Endpoints
  complaints: {
    create: (payload) => apiRequest('/complaints', { method: 'POST', body: payload }),
    list: (params = {}) => {
      const query = new URLSearchParams();
      if (params.status) query.append('status', params.status);
      if (params.category) query.append('category', params.category);
      if (params.ward) query.append('ward', params.ward);
      if (params.minLat !== undefined && params.minLat !== null) query.append('minLat', params.minLat);
      if (params.maxLat !== undefined && params.maxLat !== null) query.append('maxLat', params.maxLat);
      if (params.minLng !== undefined && params.minLng !== null) query.append('minLng', params.minLng);
      if (params.maxLng !== undefined && params.maxLng !== null) query.append('maxLng', params.maxLng);
      if (params.page !== undefined) query.append('page', params.page);
      if (params.size !== undefined) query.append('size', params.size);
      const qs = query.toString();
      return apiRequest(`/complaints${qs ? '?' + qs : ''}`);
    },
    getPublicMap: (params = {}) => {
      const query = new URLSearchParams();
      if (params.minLat !== undefined && params.minLat !== null) query.append('minLat', params.minLat);
      if (params.maxLat !== undefined && params.maxLat !== null) query.append('maxLat', params.maxLat);
      if (params.minLng !== undefined && params.minLng !== null) query.append('minLng', params.minLng);
      if (params.maxLng !== undefined && params.maxLng !== null) query.append('maxLng', params.maxLng);
      if (params.status) query.append('status', params.status);
      if (params.category) query.append('category', params.category);
      if (params.ward) query.append('ward', params.ward);
      if (params.limit !== undefined) query.append('limit', params.limit);
      const qs = query.toString();
      return apiRequest(`/complaints/public/map${qs ? '?' + qs : ''}`);
    },
    getNearby: (params = {}) => {
      const query = new URLSearchParams();
      if (params.lat !== undefined && params.lat !== null) query.append('lat', params.lat);
      if (params.lng !== undefined && params.lng !== null) query.append('lng', params.lng);
      if (params.radiusKm !== undefined && params.radiusKm !== null) query.append('radiusKm', params.radiusKm);
      if (params.category) query.append('category', params.category);
      if (params.status) query.append('status', params.status);
      if (params.limit !== undefined) query.append('limit', params.limit);
      const qs = query.toString();
      return apiRequest(`/complaints/nearby${qs ? '?' + qs : ''}`);
    },
    getPublicNearby: (params = {}) => {
      const query = new URLSearchParams();
      if (params.lat !== undefined && params.lat !== null) query.append('lat', params.lat);
      if (params.lng !== undefined && params.lng !== null) query.append('lng', params.lng);
      if (params.radiusKm !== undefined && params.radiusKm !== null) query.append('radiusKm', params.radiusKm);
      if (params.category) query.append('category', params.category);
      if (params.status) query.append('status', params.status);
      if (params.limit !== undefined) query.append('limit', params.limit);
      const qs = query.toString();
      return apiRequest(`/complaints/public/nearby${qs ? '?' + qs : ''}`);
    },
    getById: (id) => apiRequest(`/complaints/${encodeURIComponent(id)}`),
    getHistory: (id) => apiRequest(`/complaints/${encodeURIComponent(id)}/history`),
    assignWorker: (id, workerId, notes) => apiRequest(`/complaints/${encodeURIComponent(id)}/assign`, {
      method: 'POST',
      body: { workerId, notes }
    }),
    bulkAssign: (payload) => apiRequest('/complaints/bulk-assign', {
      method: 'POST',
      body: payload
    }),
    updateStatus: (id, payload) => apiRequest(`/complaints/${encodeURIComponent(id)}/status`, {
      method: 'POST',
      body: payload
    }),
    addNote: (id, note) => apiRequest(`/complaints/${encodeURIComponent(id)}/notes`, {
      method: 'POST',
      body: { note }
    }),
    submitEvidence: (id, formData) => apiRequest(`/complaints/${encodeURIComponent(id)}/evidence`, {
      method: 'POST',
      body: formData
    }),
    uploadPhotos: (id, formData) => apiRequest(`/complaints/${encodeURIComponent(id)}/photos`, {
      method: 'POST',
      body: formData
    }),
    getPhotoPresignedUrl: (id, photoId) => apiRequest(`/complaints/${encodeURIComponent(id)}/photos/${encodeURIComponent(photoId)}/presigned-url`),
    getComplaintPhotosPresignedUrls: (id) => apiRequest(`/complaints/${encodeURIComponent(id)}/photos/presigned-urls`),
    deletePhoto: (id, photoId) => apiRequest(`/complaints/${encodeURIComponent(id)}/photos/${encodeURIComponent(photoId)}`, {
      method: 'DELETE'
    }),
    getEvidence: (id) => apiRequest(`/complaints/${encodeURIComponent(id)}/evidence`),
    adjudicateAiTriage: (id, payload) => apiRequest(`/complaints/${encodeURIComponent(id)}/ai/adjudicate`, {
      method: 'POST',
      body: payload
    }),
    suggestCategory: (payload) => apiRequest('/complaints/suggest-category', {
      method: 'POST',
      body: payload
    }),
    getPotholeAnalysis: (id) => apiRequest(`/complaints/${encodeURIComponent(id)}/ai/pothole-analysis`),
    runPotholeAnalysis: (id) => apiRequest(`/complaints/${encodeURIComponent(id)}/ai/pothole-analysis`, {
      method: 'POST'
    }),
    calibratePotholeAnalysis: (id, payload) => apiRequest(`/complaints/${encodeURIComponent(id)}/ai/pothole-analysis/calibrate`, {
      method: 'POST',
      body: payload
    }),
    getAiSummary: (id) => apiRequest(`/complaints/${encodeURIComponent(id)}/ai/summary`),
    getDuplicates: (id) => apiRequest(`/complaints/${encodeURIComponent(id)}/duplicates`),
    linkDuplicate: (id, payload) => apiRequest(`/complaints/${encodeURIComponent(id)}/duplicates/link`, {
      method: 'POST',
      body: payload
    }),
    escalate: (id, reason) => apiRequest(`/complaints/${encodeURIComponent(id)}/escalate`, {
      method: 'POST',
      body: { reason }
    }),
    confirmResolution: (id, payload = {}) => apiRequest(`/complaints/${encodeURIComponent(id)}/confirm-resolution`, {
      method: 'POST',
      body: payload
    }),
    submitFeedback: (id, payload) => apiRequest(`/complaints/${encodeURIComponent(id)}/feedback`, {
      method: 'POST',
      body: payload
    }),
    updatePriority: (id, payload) => apiRequest(`/complaints/${encodeURIComponent(id)}/priority`, {
      method: 'PATCH',
      body: payload
    }),
    getRecommendedWorkers: (id) => apiRequest(`/complaints/${encodeURIComponent(id)}/recommended-workers`),
    rejectResolution: (id, payload, photoFile = null) => {
      if (photoFile) {
        const formData = new FormData();
        formData.append('reason', (payload && payload.reason) || '');
        if (payload && payload.version !== undefined && payload.version !== null) {
          formData.append('version', payload.version);
        }
        formData.append('photo', photoFile);
        return apiRequest(`/complaints/${encodeURIComponent(id)}/reject-resolution`, {
          method: 'POST',
          body: formData
        });
      }
      return apiRequest(`/complaints/${encodeURIComponent(id)}/reject-resolution`, {
        method: 'POST',
        body: payload
      });
    },
    getPublicTrustScores: (params = {}) => {
      const query = new URLSearchParams();
      if (params.from) query.append('from', params.from);
      if (params.to) query.append('to', params.to);
      const qs = query.toString();
      return apiRequest(`/complaints/public/trust${qs ? '?' + qs : ''}`);
    },
    downloadReceipt: async (id) => {
      const baseUrl = getApiBaseUrl();
      let url;
      if (baseUrl.startsWith('http://') || baseUrl.startsWith('https://')) {
        url = `${baseUrl}/complaints/${encodeURIComponent(id)}/receipt`;
      } else if (typeof window !== 'undefined' && window.location) {
        url = `${baseUrl}/complaints/${encodeURIComponent(id)}/receipt`;
      } else {
        url = `http://localhost:8080${baseUrl}/complaints/${encodeURIComponent(id)}/receipt`;
      }
      const headers = { 'Accept': 'application/pdf' };
      const res = await fetch(url, { method: 'GET', headers, credentials: 'include' });
      if (!res.ok) {
        let msg = `HTTP ${res.status}: Failed to download receipt`;
        try {
          const json = await res.json();
          if (json?.message) msg = json.message;
        } catch (_) {}
        const err = new Error(msg);
        err.status = res.status;
        throw err;
      }
      return await res.blob();
    }
  },

  // Supervisor Operations (SLA & Escalation Management)
  supervisor: {
    getEscalations: (params = {}) => {
      const query = new URLSearchParams();
      if (params.page !== undefined && params.page !== null) query.append('page', params.page);
      if (params.size !== undefined && params.size !== null) query.append('size', params.size);
      if (params.ward && params.ward !== 'ALL') query.append('ward', params.ward);
      if (params.category && params.category !== 'ALL') query.append('category', params.category);
      const qs = query.toString();
      return apiRequest(`/supervisor/escalations${qs ? '?' + qs : ''}`);
    },
    reassignWorker: (id, payload) => apiRequest(`/supervisor/complaints/${encodeURIComponent(id)}/reassign`, {
      method: 'POST',
      body: payload
    }),
    extendSla: (id, payload) => apiRequest(`/supervisor/complaints/${encodeURIComponent(id)}/extend-sla`, {
      method: 'POST',
      body: payload
    }),
    deEscalate: (id, payload) => apiRequest(`/supervisor/complaints/${encodeURIComponent(id)}/de-escalate`, {
      method: 'POST',
      body: payload
    }),
    getWorkers: () => apiRequest('/supervisor/workers'),
    getAnalyticsSummary: (params = {}) => {
      const query = new URLSearchParams();
      if (params.from) query.append('from', params.from);
      if (params.to) query.append('to', params.to);
      if (params.ward && params.ward !== 'ALL') query.append('ward', params.ward);
      if (params.category && params.category !== 'ALL') query.append('category', params.category);
      const qs = query.toString();
      return apiRequest(`/supervisor/analytics/summary${qs ? '?' + qs : ''}`);
    }
  },

  // Public Features Endpoint
  features: {
    getFeatures: () => apiRequest('/public/features')
  },

  // GIS Endpoints
  gis: {
    reverseGeocode: (lat, lng) => apiRequest(`/gis/reverse-geocode?lat=${encodeURIComponent(lat)}&lng=${encodeURIComponent(lng)}`),
    getBoundariesState: () => apiRequest('/gis/boundaries/state'),
    getBoundariesZones: () => apiRequest('/gis/boundaries/zones'),
    getHotspots: (params = {}) => {
      const query = new URLSearchParams();
      if (params.minLat !== undefined && params.minLat !== null) query.append('minLat', params.minLat);
      if (params.maxLat !== undefined && params.maxLat !== null) query.append('maxLat', params.maxLat);
      if (params.minLng !== undefined && params.minLng !== null) query.append('minLng', params.minLng);
      if (params.maxLng !== undefined && params.maxLng !== null) query.append('maxLng', params.maxLng);
      if (params.days !== undefined && params.days !== null) query.append('days', params.days);
      if (params.category) query.append('category', params.category);
      if (params.limit !== undefined && params.limit !== null) query.append('limit', params.limit);
      const qs = query.toString();
      return apiRequest(`/gis/hotspots${qs ? '?' + qs : ''}`);
    },
    validateLocation: (payload) => apiRequest('/gis/validate-location', {
      method: 'POST',
      body: payload
    })
  },

  // Citizen Account Management (Phase 2.3.1)
  citizen: {
    exportAccountData: () => apiRequest('/citizen/account/export'),
    deleteAccount: (password) => apiRequest('/citizen/account/delete', {
      method: 'POST',
      body: { password }
    }),
    updateProfile: (payload) => apiRequest('/citizen/account/profile', {
      method: 'PUT',
      body: payload
    }),
    uploadProfilePhoto: (file) => {
      const fd = new FormData();
      fd.append('file', file);
      return apiRequest('/citizen/account/profile/photo', {
        method: 'POST',
        body: fd
      });
    },
    deleteProfilePhoto: () => apiRequest('/citizen/account/profile/photo', {
      method: 'DELETE'
    })
  },

  // Notification Endpoints (Phase 5)
  notifications: {
    list: (params = {}) => {
      const query = new URLSearchParams();
      if (params.page !== undefined && params.page !== null) query.append('page', params.page);
      if (params.size !== undefined && params.size !== null) query.append('size', params.size);
      if (params.unreadOnly !== undefined && params.unreadOnly !== null) query.append('unreadOnly', params.unreadOnly);
      const qs = query.toString();
      return apiRequest(`/notifications${qs ? '?' + qs : ''}`);
    },
    getUnreadCount: () => apiRequest('/notifications/unread-count'),
    markAsRead: (id) => apiRequest(`/notifications/${encodeURIComponent(id)}/read`, { method: 'PATCH' }),
    markAllAsRead: () => apiRequest('/notifications/read-all', { method: 'PATCH' })
  },

  // Officer Operations & Analytics Endpoints (Phase 6)
  officer: {
    getWorkers: (department) => {
      const qs = department ? `?department=${encodeURIComponent(department)}` : '';
      return apiRequest(`/officer/workers${qs}`);
    },
    getAnalyticsSummary: (params = {}) => {
      const query = new URLSearchParams();
      if (params.from) query.append('from', params.from);
      if (params.to) query.append('to', params.to);
      if (params.ward && params.ward !== 'ALL') query.append('ward', params.ward);
      if (params.category && params.category !== 'ALL') query.append('category', params.category);
      const qs = query.toString();
      return apiRequest(`/officer/analytics/summary${qs ? '?' + qs : ''}`);
    },
    getClosureTrustScores: (params = {}) => {
      const query = new URLSearchParams();
      if (params.from) query.append('from', params.from);
      if (params.to) query.append('to', params.to);
      if (params.ward && params.ward !== 'ALL') query.append('ward', params.ward);
      const qs = query.toString();
      return apiRequest(`/officer/analytics/trust${qs ? '?' + qs : ''}`);
    }
  },

  // Admin Endpoints
  admin: {
    getDashboardSummary: () => apiRequest('/admin/dashboard/summary'),
    getUsers: (params = {}) => {
      const query = new URLSearchParams();
      if (params.page !== undefined && params.page !== null) query.append('page', params.page);
      if (params.size !== undefined && params.size !== null) query.append('size', params.size);
      if (params.role && params.role !== 'ALL') query.append('role', params.role);
      if (params.status && params.status !== 'ALL') query.append('status', params.status);
      if (params.search) query.append('search', params.search);
      const qs = query.toString();
      return apiRequest(`/admin/users${qs ? '?' + qs : ''}`);
    },
    getUserById: (id) => apiRequest(`/admin/users/${encodeURIComponent(id)}`),
    createStaff: (payload) => apiRequest('/admin/users', {
      method: 'POST',
      body: payload
    }),
    updateUserStatus: (id, payload) => apiRequest(`/admin/users/${encodeURIComponent(id)}/status`, {
      method: 'PATCH',
      body: payload
    }),
    getAuditLogs: (params = {}) => {
      const query = new URLSearchParams();
      if (params.page !== undefined && params.page !== null) query.append('page', params.page);
      if (params.size !== undefined && params.size !== null) query.append('size', params.size);
      if (params.action && params.action !== 'ALL') query.append('action', params.action);
      if (params.actor) query.append('actor', params.actor);
      if (params.startDate) query.append('startDate', params.startDate);
      if (params.endDate) query.append('endDate', params.endDate);
      const qs = query.toString();
      return apiRequest(`/admin/audit-logs${qs ? '?' + qs : ''}`);
    },
    getSlaPolicies: () => apiRequest('/admin/sla-policies'),
    getDemoStatus: () => apiRequest('/admin/demo/status'),
    resetDemoData: () => apiRequest('/admin/demo/reset', { method: 'POST' }),
    getStaffPerformance: (params = {}) => {
      const query = new URLSearchParams();
      if (params.department && params.department !== 'ALL') query.append('department', params.department);
      if (params.startDate) query.append('startDate', params.startDate);
      if (params.endDate) query.append('endDate', params.endDate);
      const qs = query.toString();
      return apiRequest(`/admin/analytics/staff-performance${qs ? '?' + qs : ''}`);
    },
    getAreaPerformance: (params = {}) => {
      const query = new URLSearchParams();
      if (params.ward && params.ward !== 'ALL') query.append('ward', params.ward);
      if (params.startDate) query.append('startDate', params.startDate);
      if (params.endDate) query.append('endDate', params.endDate);
      const qs = query.toString();
      return apiRequest(`/admin/analytics/area-performance${qs ? '?' + qs : ''}`);
    },
    getCategoryPerformance: (params = {}) => {
      const query = new URLSearchParams();
      if (params.startDate) query.append('startDate', params.startDate);
      if (params.endDate) query.append('endDate', params.endDate);
      const qs = query.toString();
      return apiRequest(`/admin/analytics/category-performance${qs ? '?' + qs : ''}`);
    },
    getMonthlyAnalytics: (params = {}) => {
      const query = new URLSearchParams();
      if (params.year) query.append('year', params.year);
      const qs = query.toString();
      return apiRequest(`/admin/analytics/monthly${qs ? '?' + qs : ''}`);
    },
    getYearlyAnalytics: () => apiRequest('/admin/analytics/yearly'),
    getMunicipalSummary: (params = {}) => {
      const query = new URLSearchParams();
      if (params.startDate) query.append('startDate', params.startDate);
      if (params.endDate) query.append('endDate', params.endDate);
      if (params.ward && params.ward !== 'ALL') query.append('ward', params.ward);
      if (params.category && params.category !== 'ALL') query.append('category', params.category);
      if (params.cohortBasis) query.append('cohortBasis', params.cohortBasis);
      const qs = query.toString();
      return apiRequest(`/admin/analytics/summary${qs ? '?' + qs : ''}`);
    },
    getDepartmentPerformance: (params = {}) => {
      const query = new URLSearchParams();
      if (params.department && params.department !== 'ALL') query.append('department', params.department);
      if (params.startDate) query.append('startDate', params.startDate);
      if (params.endDate) query.append('endDate', params.endDate);
      const qs = query.toString();
      return apiRequest(`/admin/analytics/departments${qs ? '?' + qs : ''}`);
    },
    getWardSpatialAnalytics: (params = {}) => {
      const query = new URLSearchParams();
      if (params.startDate) query.append('startDate', params.startDate);
      if (params.endDate) query.append('endDate', params.endDate);
      if (params.category && params.category !== 'ALL') query.append('category', params.category);
      const qs = query.toString();
      return apiRequest(`/admin/analytics/spatial/wards${qs ? '?' + qs : ''}`);
    },
    getCivicAnomalies: (params = {}) => {
      const query = new URLSearchParams();
      if (params.minSample) query.append('minSample', params.minSample);
      if (params.surgeThreshold) query.append('surgeThreshold', params.surgeThreshold);
      const qs = query.toString();
      return apiRequest(`/admin/analytics/anomalies${qs ? '?' + qs : ''}`);
    },
    downloadExecutivePdf: async (params = {}) => {
      const query = new URLSearchParams();
      if (params.department && params.department !== 'ALL') query.append('department', params.department);
      if (params.ward && params.ward !== 'ALL') query.append('ward', params.ward);
      if (params.startDate) query.append('startDate', params.startDate);
      if (params.endDate) query.append('endDate', params.endDate);
      const qs = query.toString();
      const baseUrl = getApiBaseUrl();
      const url = `${baseUrl.startsWith('http') ? baseUrl : ''}/admin/analytics/export/pdf${qs ? '?' + qs : ''}`;
      const res = await fetch(url, { method: 'GET', credentials: 'include' });
      if (!res.ok) {
        throw new Error(`Failed to export PDF: HTTP ${res.status}`);
      }
      return await res.blob();
    },
    downloadAnalyticsCsv: async (params = {}) => {
      const query = new URLSearchParams();
      if (params.reportType) query.append('reportType', params.reportType);
      if (params.department && params.department !== 'ALL') query.append('department', params.department);
      if (params.ward && params.ward !== 'ALL') query.append('ward', params.ward);
      if (params.year) query.append('year', params.year);
      if (params.startDate) query.append('startDate', params.startDate);
      if (params.endDate) query.append('endDate', params.endDate);
      const qs = query.toString();
      const baseUrl = getApiBaseUrl();
      const url = `${baseUrl.startsWith('http') ? baseUrl : ''}/admin/analytics/export/csv${qs ? '?' + qs : ''}`;
      const res = await fetch(url, { method: 'GET', credentials: 'include' });
      if (!res.ok) {
        throw new Error(`Failed to export CSV: HTTP ${res.status}`);
      }
      return await res.blob();
    }
  }
};

export default apiClient;
