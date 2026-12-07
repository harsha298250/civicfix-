import {
  signInWithEmailAndPassword,
  createUserWithEmailAndPassword,
  signOut as firebaseSignOut,
  updateProfile,
  GoogleAuthProvider,
  signInWithPopup,
  signInWithRedirect,
  getRedirectResult,
  sendPasswordResetEmail,
  verifyPasswordResetCode,
  confirmPasswordReset,
  sendEmailVerification,
  applyActionCode,
  setPersistence,
  browserLocalPersistence,
  browserSessionPersistence,
  onAuthStateChanged,
  reload
} from 'firebase/auth';
import { auth, isFirebaseConfigured } from './firebaseConfig.js';
import { apiClient } from './apiClient.js';
import { authService } from './authService.js';

/**
 * CivicFix Platform — Frontend Firebase Authentication Service
 * 
 * Orchestrates:
 * 1. Firebase Google Sign-In & Email/Password Authentication in the browser
 * 2. Firebase ID token retrieval (JWT)
 * 3. Token dispatch to Spring Boot backend (POST /api/auth/firebase/session)
 * 4. Password reset, email verification, and session persistence management
 * 5. Coordinated logout across both Firebase and Spring Boot session
 */

export function mapFirebaseAuthError(fbErr) {
  const code = fbErr?.code || '';
  switch (code) {
    case 'auth/wrong-password':
      return 'Incorrect password. Please check your password and try again.';
    case 'auth/user-not-found':
      return 'No account found with this email address.';
    case 'auth/invalid-credential':
    case 'auth/invalid-login-credentials':
      return 'Invalid email address or password. Please verify your credentials.';
    case 'auth/missing-password':
      return 'Please enter your account password.';
    case 'auth/operation-not-allowed':
      return 'This sign-in method is not enabled in Firebase Authentication. Please enable it in Firebase Console.';
    case 'auth/account-exists-with-different-credential':
      return 'An account already exists with this email using a different sign-in method. Please sign in with your password first.';
    case 'auth/invalid-email':
      return 'Please enter a valid email address.';
    case 'auth/user-disabled':
      return 'Your account has been disabled. Please contact your municipal administrator.';
    case 'auth/unauthorized-domain': {
      const host = typeof window !== 'undefined' && window.location?.hostname ? window.location.hostname : 'civicfix-frontend-qkgw.onrender.com';
      return `This domain (${host}) is not authorized for Firebase authentication. Add it in Firebase Console Authorized domains.`;
    }
    case 'auth/network-request-failed':
      return 'Unable to connect to the authentication service. Please check your network connection.';
    case 'auth/invalid-api-key':
    case 'auth/app-not-authorized':
    case 'auth/configuration-not-found':
      return 'Authentication service configuration error. Please verify your Firebase client configuration.';
    case 'auth/internal-error':
      return 'Google Sign-In failed (auth/internal-error). Verify that the Google provider is enabled and this domain is authorized in Firebase Console, or sign in with email and password.';
    case 'auth/missing-email':
      return 'Please enter your registered email address.';
    case 'auth/invalid-action-code':
    case 'auth/expired-action-code':
      return 'This verification or password reset link is invalid or has expired. Please request a new one.';
    case 'auth/too-many-requests':
      return 'Too many failed login attempts. Access temporarily disabled for security. Please try again later.';
    case 'auth/popup-closed-by-user':
      return 'Google sign-in popup was closed before completing authentication.';
    case 'auth/popup-blocked':
      return 'Google sign-in popup was blocked by your browser. Please allow popups for this site.';
    case 'auth/email-already-in-use':
      return 'An account with this email address is already registered. Please sign in instead.';
    case 'auth/weak-password':
      return 'Password must be at least 8 characters long.';
    default:
      return fbErr?.message || 'Authentication failed. Please try again.';
  }
}

export function maskEmail(email) {
  if (!email || typeof email !== 'string' || !email.includes('@')) return email || '';
  const [local, domain] = email.trim().split('@');
  if (!local) return `***@${domain}`;
  const visible = local.slice(0, Math.min(2, local.length));
  return `${visible}${'*'.repeat(Math.max(2, local.length - visible.length))}@${domain}`;
}

function getVerificationActionCodeSettings() {
  if (typeof window !== 'undefined' && window.location?.origin) {
    return {
      url: `${window.location.origin}/verify-email`,
      handleCodeInApp: false
    };
  }
  return undefined;
}

function mapBackendSessionUser(backendUser, firebaseUser, authSource = 'FIREBASE_SESSION') {
  return {
    id: String(backendUser.id),
    backendId: String(backendUser.id),
    name: backendUser.name || firebaseUser?.displayName || 'Citizen User',
    email: backendUser.email || firebaseUser?.email || '',
    phone: backendUser.phone || '',
    role: backendUser.role || 'CITIZEN',
    roles: backendUser.roles || [backendUser.role || 'CITIZEN'],
    department: backendUser.department || '',
    ward: backendUser.ward || null,
    district: backendUser.district || null,
    zone: backendUser.zone || null,
    profilePhotoUrl: backendUser.profilePhotoUrl || null,
    trustScore: backendUser.trustScore ?? 90,
    status: backendUser.accountStatus || 'ACTIVE',
    isLiveBackend: true,
    authSource
  };
}

async function exchangeFirebaseSession(idToken, metadata) {
  try {
    const response = await apiClient.auth.createFirebaseSession(idToken, metadata);
    return response?.data || response;
  } catch (err) {
    if (err?.isServerUnreachable || err?.status === 0 || err?.status === 408 || err?.status >= 502) {
      throw new Error('CivicFix backend server is waking up or temporarily unavailable. Please wait a moment and try again.');
    }
    throw new Error(err?.message || 'Unable to establish session with CivicFix server.');
  }
}

export const firebaseAuthService = {
  isConfigured: () => isFirebaseConfigured(),

  /**
   * Retrieve current Firebase user ID token if signed in
   */
  getIdToken: async (forceRefresh = false) => {
    if (!auth || !auth.currentUser) return null;
    return auth.currentUser.getIdToken(forceRefresh);
  },

  /**
   * Sign in with Google via Firebase Authentication popup
   */
  signInWithGoogle: async (rememberMe = false) => {
    if (!isFirebaseConfigured() || !auth) {
      throw new Error('Firebase Authentication is not configured in this environment.');
    }

    try {
      if (rememberMe) {
        await setPersistence(auth, browserLocalPersistence);
      } else {
        await setPersistence(auth, browserSessionPersistence);
      }
    } catch (e) {
      // Non-fatal if persistence cannot be adjusted
    }

    const provider = new GoogleAuthProvider();
    provider.addScope('email');
    provider.addScope('profile');

    let userCredential;
    try {
      userCredential = await signInWithPopup(auth, provider);
      try {
        if (typeof sessionStorage !== 'undefined') {
          sessionStorage.removeItem('civicfix_google_redirect_attempted');
        }
      } catch (_) {}
    } catch (fbErr) {
      const canFallbackToRedirect =
        fbErr?.code === 'auth/popup-blocked' ||
        fbErr?.code === 'auth/operation-not-supported-in-this-environment' ||
        fbErr?.code === 'auth/internal-error';
      let alreadyAttempted = false;
      try {
        if (typeof sessionStorage !== 'undefined') {
          alreadyAttempted = sessionStorage.getItem('civicfix_google_redirect_attempted') === '1';
        }
      } catch (_) {}

      if (canFallbackToRedirect && !alreadyAttempted) {
        try {
          if (typeof sessionStorage !== 'undefined') {
            sessionStorage.setItem('civicfix_google_redirect_remember', rememberMe ? '1' : '0');
            sessionStorage.setItem('civicfix_google_redirect_attempted', '1');
          }
        } catch (_) {}
        await signInWithRedirect(auth, provider);
        return { redirectInitiated: true };
      }
      throw new Error(mapFirebaseAuthError(fbErr));
    }
    const firebaseUser = userCredential.user;
    if (!firebaseUser.emailVerified) {
      throw new Error('Your email address is not verified. Please verify your email before signing in.');
    }
    const idToken = await firebaseUser.getIdToken();

    let backendUser;
    try {
      backendUser = await exchangeFirebaseSession(idToken, { rememberMe, loginOnly: true });
    } catch (err) {
      try {
        await firebaseSignOut(auth);
      } catch (_) {}
      throw err;
    }

    const liveUser = {
      id: String(backendUser.id),
      backendId: String(backendUser.id),
      name: backendUser.name || firebaseUser.displayName || 'Citizen User',
      email: backendUser.email || firebaseUser.email || '',
      phone: backendUser.phone || '',
      role: backendUser.role || 'CITIZEN',
      roles: backendUser.roles || [backendUser.role || 'CITIZEN'],
      department: backendUser.department || '',
      ward: backendUser.ward || null,
      district: backendUser.district || null,
      zone: backendUser.zone || null,
      profilePhotoUrl: backendUser.profilePhotoUrl || null,
      trustScore: backendUser.trustScore ?? 90,
      status: backendUser.accountStatus || 'ACTIVE',
      isLiveBackend: true,
      authSource: 'FIREBASE_GOOGLE_SESSION'
    };

    if (liveUser.status !== 'PENDING_VERIFICATION') {
      authService.setCurrentUser(liveUser);
    }
    return liveUser;
  },

  /**
   * Authenticate with Firebase Email and Password, then establish Spring Boot session
   */
  signInWithEmail: async (email, password, rememberMe = false) => {
    if (!isFirebaseConfigured() || !auth) {
      throw new Error('Firebase Authentication is not configured in this environment.');
    }

    if (!email || !email.trim()) {
      throw new Error('Please enter your registered email address.');
    }

    if (!password) {
      throw new Error('Please enter your account password.');
    }

    try {
      if (rememberMe) {
        await setPersistence(auth, browserLocalPersistence);
      } else {
        await setPersistence(auth, browserSessionPersistence);
      }
    } catch (e) {
      // Non-fatal
    }

    // 1. Authenticate with Firebase
    let userCredential;
    try {
      userCredential = await signInWithEmailAndPassword(auth, email.trim(), password);
    } catch (fbErr) {
      if (import.meta.env?.DEV) {
        console.error('[Firebase Auth] signInWithEmail error:', fbErr?.code, fbErr?.message);
      }
      throw new Error(mapFirebaseAuthError(fbErr));
    }
    const firebaseUser = userCredential.user;
    if (!firebaseUser.emailVerified) {
      try {
        await reload(firebaseUser);
      } catch {
        // Ignore reload error
      }
      if (!firebaseUser.emailVerified) {
        const unverifiedErr = new Error('Your email address is not verified. Please verify your email before signing in.');
        unverifiedErr.code = 'CIVICFIX_EMAIL_UNVERIFIED';
        unverifiedErr.email = firebaseUser.email || email.trim();
        throw unverifiedErr;
      }
    }

    // 2. Retrieve Firebase ID token (JWT)
    const idToken = await firebaseUser.getIdToken(true);

    // 3. Send ID token to Spring Boot backend to verify and establish server-side HTTP session
    let backendUser;
    try {
      backendUser = await exchangeFirebaseSession(idToken, { rememberMe, loginOnly: true });
    } catch (err) {
      try {
        await firebaseSignOut(auth);
      } catch (_) {}
      throw err;
    }

    // 4. Update in-memory frontend session state
    const liveUser = {
      id: String(backendUser.id),
      backendId: String(backendUser.id),
      name: backendUser.name || firebaseUser.displayName || 'Citizen User',
      email: backendUser.email || firebaseUser.email || email.trim(),
      phone: backendUser.phone || '',
      role: backendUser.role || 'CITIZEN',
      roles: backendUser.roles || [backendUser.role || 'CITIZEN'],
      department: backendUser.department || '',
      ward: backendUser.ward || null,
      district: backendUser.district || null,
      zone: backendUser.zone || null,
      profilePhotoUrl: backendUser.profilePhotoUrl || null,
      trustScore: backendUser.trustScore ?? 90,
      status: backendUser.accountStatus || 'ACTIVE',
      isLiveBackend: true,
      authSource: 'FIREBASE_SESSION'
    };

    if (liveUser.status !== 'PENDING_VERIFICATION') {
      authService.setCurrentUser(liveUser);
    }
    return liveUser;
  },

  /**
   * Register a new Citizen account with Firebase Email/Password, send verification email,
   * and hold backend provisioning until emailVerified === true.
   */
  registerCitizen: async ({ email, password, name, ward, phone }) => {
    if (!isFirebaseConfigured() || !auth) {
      throw new Error('Firebase Authentication is not configured in this environment.');
    }

    if (!email || !email.trim()) {
      throw new Error('Please enter a valid email address.');
    }

    if (!password || password.length < 8) {
      throw new Error('Password must be at least 8 characters long.');
    }

    // 1. Create account with Firebase
    let userCredential;
    try {
      userCredential = await createUserWithEmailAndPassword(auth, email.trim(), password);
    } catch (fbErr) {
      const code = fbErr.code || '';
      if (code === 'auth/email-already-in-use') {
        const err = new Error('An account with this email address already exists in Firebase. Sign in with your password to verify or recover it.');
        err.code = 'auth/email-already-in-use';
        throw err;
      } else if (code === 'auth/weak-password') {
        throw new Error('Password must be at least 8 characters long.');
      } else if (code === 'auth/invalid-email') {
        throw new Error('Please enter a valid email address.');
      } else {
        throw new Error(mapFirebaseAuthError(fbErr));
      }
    }
    const firebaseUser = userCredential.user;

    // 2. Update Firebase display name if provided
    if (name && name.trim()) {
      try {
        await updateProfile(firebaseUser, { displayName: name.trim() });
      } catch {
        // Non-fatal
      }
    }

    // 3. Persist pending citizen metadata for same-browser completion after email verification
    try {
      if (typeof sessionStorage !== 'undefined') {
        sessionStorage.setItem(
          'civicfix_pending_registration',
          JSON.stringify({
            email: email.trim().toLowerCase(),
            name: name?.trim() || '',
            ward: ward?.trim() || '',
            phone: phone?.trim() || ''
          })
        );
      }
    } catch (_) {}

    // 4. Send Firebase email verification link before backend provisioning
    await sendEmailVerification(firebaseUser, getVerificationActionCodeSettings());

    return {
      status: 'PENDING_VERIFICATION',
      requiresVerification: true,
      email: email.trim(),
      maskedEmail: maskEmail(email.trim()),
      role: 'CITIZEN'
    };
  },

  /**
   * Complete citizen backend provisioning & session creation after Firebase email verification
   */
  completeVerifiedRegistration: async (metadataOverride = null) => {
    if (!isFirebaseConfigured() || !auth || !auth.currentUser) {
      throw new Error('No active Firebase user session found. Please sign in after verifying your email.');
    }

    await reload(auth.currentUser);
    if (!auth.currentUser.emailVerified) {
      return { verified: false, user: null };
    }

    let pendingMeta = {};
    try {
      if (typeof sessionStorage !== 'undefined') {
        const raw = sessionStorage.getItem('civicfix_pending_registration');
        if (raw) pendingMeta = JSON.parse(raw);
      }
    } catch (_) {}

    const meta = metadataOverride || pendingMeta || {};
    const idToken = await auth.currentUser.getIdToken(true);
    const backendUser = await exchangeFirebaseSession(idToken, {
      name: meta.name?.trim() || auth.currentUser.displayName || undefined,
      ward: meta.ward?.trim() || undefined,
      phone: meta.phone?.trim() || undefined
    });

    try {
      if (typeof sessionStorage !== 'undefined') {
        sessionStorage.removeItem('civicfix_pending_registration');
      }
    } catch (_) {}

    const liveUser = mapBackendSessionUser(backendUser, auth.currentUser, 'FIREBASE_SESSION');
    if (liveUser.status !== 'PENDING_VERIFICATION') {
      authService.setCurrentUser(liveUser);
    }
    return { verified: true, user: liveUser };
  },

  /**
   * Recover an existing Firebase account (e.g., after auth/email-already-in-use)
   * using the user's password: if unverified, sends verification email; if verified,
   * establishes backend session cleanly.
   */
  recoverUnverifiedAccount: async (email, password, metadataOverride = null) => {
    if (!isFirebaseConfigured() || !auth) {
      throw new Error('Firebase Authentication is not configured in this environment.');
    }
    if (!email || !email.trim() || !password) {
      throw new Error('Please enter both your email address and password to verify or recover your account.');
    }

    let cred;
    try {
      cred = await signInWithEmailAndPassword(auth, email.trim(), password);
    } catch (fbErr) {
      throw new Error(mapFirebaseAuthError(fbErr));
    }

    const firebaseUser = cred.user;
    await reload(firebaseUser);

    if (!firebaseUser.emailVerified) {
      if (metadataOverride) {
        try {
          if (typeof sessionStorage !== 'undefined') {
            sessionStorage.setItem('civicfix_pending_registration', JSON.stringify(metadataOverride));
          }
        } catch (_) {}
      }
      await sendEmailVerification(firebaseUser, getVerificationActionCodeSettings());
      return {
        status: 'PENDING_VERIFICATION',
        requiresVerification: true,
        email: firebaseUser.email || email.trim(),
        maskedEmail: maskEmail(firebaseUser.email || email.trim())
      };
    }

    const idToken = await firebaseUser.getIdToken(true);
    const backendUser = await exchangeFirebaseSession(idToken, metadataOverride || {});
    const liveUser = mapBackendSessionUser(backendUser, firebaseUser, 'FIREBASE_SESSION');
    authService.setCurrentUser(liveUser);
    return { status: 'VERIFIED', user: liveUser };
  },

  /**
   * Complete Google Sign-In after a signInWithRedirect fallback flow
   */
  handleGoogleRedirectResult: async () => {
    if (!isFirebaseConfigured() || !auth) {
      return null;
    }
    let result;
    try {
      result = await getRedirectResult(auth);
      if (typeof sessionStorage !== 'undefined') {
        sessionStorage.removeItem('civicfix_google_redirect_attempted');
      }
    } catch (fbErr) {
      if (typeof sessionStorage !== 'undefined') {
        sessionStorage.removeItem('civicfix_google_redirect_attempted');
      }
      throw new Error(mapFirebaseAuthError(fbErr));
    }
    if (!result?.user) {
      return null;
    }
    const firebaseUser = result.user;
    if (!firebaseUser.emailVerified) {
      throw new Error('Your email address is not verified. Please verify your email before signing in.');
    }
    let rememberMe = false;
    try {
      if (typeof sessionStorage !== 'undefined') {
        rememberMe = sessionStorage.getItem('civicfix_google_redirect_remember') === '1';
        sessionStorage.removeItem('civicfix_google_redirect_remember');
      }
    } catch (_) {}

    const idToken = await firebaseUser.getIdToken();
    let backendUser;
    try {
      backendUser = await exchangeFirebaseSession(idToken, { rememberMe, loginOnly: true });
    } catch (err) {
      try {
        await firebaseSignOut(auth);
      } catch (_) {}
      throw err;
    }
    const liveUser = mapBackendSessionUser(backendUser, firebaseUser, 'FIREBASE_GOOGLE_SESSION');

    if (liveUser.status !== 'PENDING_VERIFICATION') {
      authService.setCurrentUser(liveUser);
    }
    return liveUser;
  },

  /**
   * Register or sign in a staff member during account activation to retrieve Firebase ID token
   */
  registerOrLinkStaff: async (email, password) => {
    if (!isFirebaseConfigured() || !auth) {
      return null;
    }
    let userCredential;
    try {
      userCredential = await createUserWithEmailAndPassword(auth, email.trim(), password);
    } catch (fbErr) {
      if (fbErr.code === 'auth/email-already-in-use') {
        userCredential = await signInWithEmailAndPassword(auth, email.trim(), password);
      } else {
        throw fbErr;
      }
    }
    return userCredential.user.getIdToken();
  },

  /**
   * Trigger Firebase Password Reset Email
   */
  sendPasswordReset: async (email) => {
    if (!isFirebaseConfigured() || !auth) {
      throw new Error('Firebase Authentication is not configured in this environment.');
    }
    if (!email || !email.trim()) {
      throw new Error('Please enter your email address.');
    }
    try {
      await sendPasswordResetEmail(auth, email.trim());
    } catch (fbErr) {
      if (fbErr?.code === 'auth/user-not-found') {
        return; // Preserve account-enumeration protection
      }
      throw new Error(mapFirebaseAuthError(fbErr));
    }
  },

  /**
   * Verify Firebase Password Reset action code (oobCode) before showing password inputs
   */
  verifyPasswordResetCodeToken: async (oobCode) => {
    if (!isFirebaseConfigured() || !auth) {
      throw new Error('Firebase Authentication is not configured in this environment.');
    }
    return await verifyPasswordResetCode(auth, oobCode);
  },

  /**
   * Confirm Password Reset via Firebase action code (oobCode)
   */
  confirmPasswordResetCode: async (oobCode, newPassword) => {
    if (!isFirebaseConfigured() || !auth) {
      throw new Error('Firebase Authentication is not configured in this environment.');
    }
    await confirmPasswordReset(auth, oobCode, newPassword);
  },

  /**
   * Verify Email using Firebase action code (oobCode)
   */
  verifyEmailWithActionCode: async (oobCode) => {
    if (!isFirebaseConfigured() || !auth) {
      throw new Error('Firebase Authentication is not configured in this environment.');
    }
    await applyActionCode(auth, oobCode);
    if (auth.currentUser) {
      await reload(auth.currentUser);
    }
  },

  /**
   * Resend email verification to current Firebase user
   */
  resendVerificationEmail: async () => {
    if (!isFirebaseConfigured() || !auth || !auth.currentUser) {
      throw new Error('No active Firebase user session found.');
    }
    try {
      await sendEmailVerification(auth.currentUser, getVerificationActionCodeSettings());
    } catch (fbErr) {
      throw new Error(mapFirebaseAuthError(fbErr));
    }
  },

  hasActiveFirebaseUser: () => Boolean(isFirebaseConfigured() && auth && auth.currentUser),

  /**
   * Reload current Firebase user and check if email is verified
   */
  checkCurrentUserVerification: async () => {
    if (!isFirebaseConfigured() || !auth || !auth.currentUser) {
      return false;
    }
    await reload(auth.currentUser);
    return !!auth.currentUser.emailVerified;
  },

  /**
   * Terminate Firebase authentication session
   */
  signOut: async () => {
    if (isFirebaseConfigured() && auth) {
      try {
        await firebaseSignOut(auth);
      } catch (err) {
        // Silently ignore sign-out errors on teardown
      }
    }
  },

  /**
   * Wait for Firebase Auth to initialize and resolve its initial user state
   * Ensures Remember Me sessions from IndexedDB are loaded before checking backend session.
   */
  waitForInitialAuth: () => {
    if (!isFirebaseConfigured() || !auth) {
      return Promise.resolve(null);
    }
    return new Promise((resolve) => {
      const unsubscribe = onAuthStateChanged(
        auth,
        (user) => {
          unsubscribe();
          resolve(user);
        },
        () => {
          resolve(null);
        }
      );
    });
  },

  /**
   * Register a listener for Firebase Auth state changes
   */
  onAuthStateChange: (callback) => {
    if (!isFirebaseConfigured() || !auth) {
      return () => {};
    }
    return onAuthStateChanged(auth, callback);
  }
};
