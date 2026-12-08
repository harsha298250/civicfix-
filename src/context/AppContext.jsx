import React, { createContext, useContext, useState, useEffect, useRef, useMemo, useCallback } from 'react';
import { authService, isDemoModeEnabled } from '../services/authService';
import { complaintService } from '../services/complaintService';
import { notificationService } from '../services/notificationService';
import apiClient from '../services/apiClient';

try {
  localStorage.removeItem('civicfix_users_v1');
  localStorage.removeItem('civicfix_audit_v1');
  localStorage.removeItem('civicfix_complaints_v2');
} catch (e) {
  // Ignore storage access errors in restricted contexts
}

const AppContext = createContext();

export const AppProvider = ({ children }) => {
  const [currentUser, setCurrentUser] = useState(() => authService.getCurrentUser());
  const [sessionLoading, setSessionLoading] = useState(() => !authService.getCurrentUser());
  const [serverUnreachable, setServerUnreachable] = useState(false);
  const [complaints, setComplaints] = useState([]);
  const [complaintsError, setComplaintsError] = useState(null);

  const [notifications, setNotifications] = useState([]);
  const [unreadCount, setUnreadCount] = useState(0);
  const [notificationsLoading, setNotificationsLoading] = useState(false);
  const [notificationsPagination, setNotificationsPagination] = useState({
    page: 0,
    size: 15,
    totalElements: 0,
    totalPages: 1,
    last: true
  });
  const isRefreshingNotifs = useRef(false);
  const isMountedRef = useRef(true);
  const complaintsInFlightRef = useRef(null);

  useEffect(() => {
    isMountedRef.current = true;
    return () => {
      isMountedRef.current = false;
    };
  }, []);

  const [loading, setLoading] = useState(true);
  const [toast, setToast] = useState(null);

  const showToast = (message, type = 'success') => {
    setToast({ message, type });
    setTimeout(() => {
      if (isMountedRef.current) setToast(null);
    }, 4000);
  };

  const refreshComplaints = async () => {
    if (complaintsInFlightRef.current) {
      return complaintsInFlightRef.current;
    }

    const executeFetch = async () => {
      if (isMountedRef.current) {
        setLoading(true);
        setComplaintsError(null);
      }

      const maxRetries = 2;
      for (let attempt = 0; attempt <= maxRetries; attempt++) {
        try {
          const data = await complaintService.getAll({ size: 200 });
          const safeList = Array.isArray(data) ? data.filter(Boolean) : [];
          if (isMountedRef.current) {
            setComplaints(safeList);
            setComplaintsError(null);
          }
          return safeList;
        } catch (e) {
          const status = e?.status;
          // Never retry permanent auth/client errors (400/401/403/404)
          if (status === 401) {
            if (isMountedRef.current) {
              authService.setCurrentUser(null);
              setCurrentUser(null);
              setComplaints([]);
              setComplaintsError(e.message || 'Session expired. Please sign in again.');
            }
            return [];
          }
          if (status === 403 || status === 400 || status === 404) {
            if (isMountedRef.current) {
              setComplaints([]);
              setComplaintsError(e.message || 'Access denied or unavailable.');
            }
            return [];
          }

          if (attempt < maxRetries) {
            await new Promise((resolve) => setTimeout(resolve, 300 * (attempt + 1)));
            continue;
          }

          console.error('Failed to load complaints', e);
          if (isMountedRef.current) {
            setComplaintsError(e.message || 'Cannot reach the server.');
            setComplaints([]);
          }
          return [];
        }
      }
      return [];
    };

    const promise = executeFetch().finally(() => {
      complaintsInFlightRef.current = null;
      if (isMountedRef.current) {
        setLoading(false);
      }
    });

    complaintsInFlightRef.current = promise;
    return promise;
  };

  const refreshNotifications = async (params = {}) => {
    if (isRefreshingNotifs.current) return;
    isRefreshingNotifs.current = true;
    setNotificationsLoading(true);
    try {
      const data = await notificationService.getNotifications(params);
      setNotifications(data.content || []);
      setNotificationsPagination({
        page: data.page,
        size: data.size,
        totalElements: data.totalElements,
        totalPages: data.totalPages,
        last: data.last
      });
      // Fetch latest accurate unread count from backend
      const count = await notificationService.getUnreadCount();
      setUnreadCount(count);
    } catch (e) {
      console.error('Failed to load notifications from backend:', e);
    } finally {
      setNotificationsLoading(false);
      isRefreshingNotifs.current = false;
    }
  };

  const refreshUnreadCount = async () => {
    try {
      const count = await notificationService.getUnreadCount();
      setUnreadCount(count);
    } catch (e) { }
  };

  useEffect(() => {
    let active = true;
    // Validate active session with Spring Boot backend on application bootstrap
    // Protected resources (complaints, notifications) are loaded only after currentUser is established.
    authService.checkSession()
      .then((liveUser) => {
        setServerUnreachable(false);
        if (liveUser) setCurrentUser(liveUser);
        else setCurrentUser(null);
      })
      .catch((err) => {
        setCurrentUser(null);
        setServerUnreachable(true);
      })
      .finally(() => {
        if (active) setSessionLoading(false);
      });

    // Synchronize Firebase Auth lifecycle state without blocking initial public page paint
    let unsubscribeFirebase = null;
    const initFirebaseListener = () => {
      import('../services/firebaseAuth')
        .then(({ firebaseAuthService }) => {
          if (!active || !firebaseAuthService || typeof firebaseAuthService.onAuthStateChange !== 'function') {
            return;
          }
          unsubscribeFirebase = firebaseAuthService.onAuthStateChange(async (firebaseUser) => {
            if (!active) return;
            if (!firebaseUser) {
              const current = authService.getCurrentUser();
              if (current && current.authSource && current.authSource.includes('FIREBASE')) {
                authService.setCurrentUser(null);
                setCurrentUser(null);
              }
            } else {
              const current = authService.getCurrentUser();
              if (!current) {
                try {
                  const liveUser = await authService.checkSession();
                  if (liveUser && active) setCurrentUser(liveUser);
                } catch (e) { }
              }
            }
          });
        })
        .catch(() => { });
    };

    const existingUser = authService.getCurrentUser();
    const isPublicUnauthPage = typeof window !== 'undefined' && (window.location.pathname === '/' || window.location.pathname === '/map');
    if (existingUser?.authSource?.includes('FIREBASE') || !isPublicUnauthPage) {
      initFirebaseListener();
    }

    return () => {
      active = false;
      if (typeof unsubscribeFirebase === 'function') {
        unsubscribeFirebase();
      }
    };
  }, []);

  useEffect(() => {
    if (currentUser) {
      refreshComplaints();
      refreshNotifications();
      refreshUnreadCount();
    } else {
      setComplaints([]);
      setComplaintsError(null);
      setNotifications([]);
      setUnreadCount(0);
    }
  }, [currentUser?.id, currentUser?.role]);

  // Phase 2.3.5: Visibility-aware polite notification polling
  useEffect(() => {
    if (!currentUser) return;

    let pollTimer = null;
    let lastPollTime = Date.now();
    const NOTIFICATION_POLL_INTERVAL_MS = 60000;

    const doPoll = async () => {
      if (typeof document !== 'undefined' && document.visibilityState === 'hidden') {
        return; // Pause polling when tab is hidden
      }
      try {
        await refreshUnreadCount();
        lastPollTime = Date.now();
      } catch (err) {
        // Ignore background polling glitches
      }
    };

    const startPolling = () => {
      if (pollTimer) clearInterval(pollTimer);
      pollTimer = setInterval(doPoll, NOTIFICATION_POLL_INTERVAL_MS);
    };

    const stopPolling = () => {
      if (pollTimer) {
        clearInterval(pollTimer);
        pollTimer = null;
      }
    };

    const handleVisibilityChange = () => {
      if (typeof document === 'undefined') return;
      if (document.visibilityState === 'visible') {
        if (Date.now() - lastPollTime >= NOTIFICATION_POLL_INTERVAL_MS) {
          doPoll();
        }
        startPolling();
      } else {
        stopPolling();
      }
    };

    if (typeof document === 'undefined' || document.visibilityState === 'visible') {
      startPolling();
    }

    if (typeof document !== 'undefined') {
      document.addEventListener('visibilitychange', handleVisibilityChange);
    }

    return () => {
      stopPolling();
      if (typeof document !== 'undefined') {
        document.removeEventListener('visibilitychange', handleVisibilityChange);
      }
    };
  }, [currentUser?.id]);

  const switchRole = (role) => {
    if (!isDemoModeEnabled()) {
      throw new Error('Demo mode is disabled. Role switching is not permitted.');
    }
    const updated = authService.switchRole(role);
    if (updated) {
      setCurrentUser(updated);
      showToast(`Switched active persona to ${role} (${updated.name})`, 'info');
    }
  };

  const markNotificationRead = async (notifId) => {
    if (!notifId) return;
    // Optimistic UI update
    setNotifications(prev => prev.map(n => n.id === notifId ? { ...n, read: true } : n));
    setUnreadCount(prev => Math.max(0, prev - 1));

    try {
      await notificationService.markAsRead(notifId);
      refreshUnreadCount();
    } catch (e) {
      console.error('Failed to mark notification read on backend:', e);
      refreshNotifications();
    }
  };

  const markAllNotificationsRead = async () => {
    // Optimistic UI update
    setNotifications(prev => prev.map(n => ({ ...n, read: true })));
    setUnreadCount(0);

    try {
      await notificationService.markAllAsRead();
      refreshUnreadCount();
    } catch (e) {
      console.error('Failed to mark all notifications read on backend:', e);
      refreshNotifications();
    }
  };

  const logout = async () => {
    await authService.logout();
    setCurrentUser(null);
    showToast('Signed out of CivicFix session.', 'info');
  };

  const resetAllData = async () => {
    try {
      const res = await apiClient.admin.resetDemoData();
      await refreshComplaints();
      showToast(res?.message || 'Demo dataset reset successfully in PostgreSQL', 'success');
      return res;
    } catch (err) {
      showToast(err.message || 'Failed to reset demo dataset on server.', 'error');
      throw err;
    }
  };

  // Data isolation helper: Returns ONLY complaints belonging to the specified citizen
  const getCitizenComplaints = useCallback((targetUser = currentUser) => {
    if (!targetUser) return [];
    return complaints.filter(c => {
      const matchId = targetUser.id && c.citizen?.id === targetUser.id;
      const matchEmail = targetUser.email && c.citizen?.email?.toLowerCase() === targetUser.email.toLowerCase();
      return matchId || matchEmail;
    });
  }, [complaints, currentUser]);

  // Authorization check: Verifies if a given complaint is owned by the current citizen
  const isComplaintOwner = useCallback((complaint, user = currentUser) => {
    if (!complaint || !user) return false;
    const matchId = user.id && complaint.citizen?.id === user.id;
    const matchEmail = user.email && complaint.citizen?.email?.toLowerCase() === user.email.toLowerCase();
    return Boolean(matchId || matchEmail);
  }, [currentUser]);

  const contextValue = useMemo(() => ({
    currentUser,
    currentPersona: currentUser, // alias for consistency
    sessionLoading,
    setCurrentUser,
    serverUnreachable,
    setServerUnreachable,
    switchRole,
    complaints,
    complaintsError,
    refreshComplaints,
    getCitizenComplaints,
    isComplaintOwner,
    notifications,
    unreadCount,
    notificationsLoading,
    notificationsPagination,
    refreshNotifications,
    refreshUnreadCount,
    markNotificationRead,
    markAllNotificationsRead,
    loading,
    toast,
    showToast,
    logout,
    resetAllData
  }), [
    currentUser,
    sessionLoading,
    serverUnreachable,
    complaints,
    complaintsError,
    notifications,
    unreadCount,
    notificationsLoading,
    notificationsPagination,
    loading,
    toast,
    getCitizenComplaints,
    isComplaintOwner
  ]);

  return (
    <AppContext.Provider value={contextValue}>
      {children}
    </AppContext.Provider>
  );
};

export const useApp = () => useContext(AppContext);
