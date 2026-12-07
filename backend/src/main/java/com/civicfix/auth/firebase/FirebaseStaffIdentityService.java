package com.civicfix.auth.firebase;

import com.civicfix.common.exception.BadRequestException;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.UserRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Synchronizes municipal staff identities with Firebase Authentication using the Firebase Admin SDK
 * whenever FirebaseApp is initialized, with compensating rollback if DB persistence fails.
 */
@Service
public class FirebaseStaffIdentityService {

    private static final Logger log = LoggerFactory.getLogger(FirebaseStaffIdentityService.class);

    public record ProvisionResult(String uid, boolean newlyCreated) {}

    public boolean isFirebaseAvailable() {
        return !FirebaseApp.getApps().isEmpty();
    }

    public ProvisionResult provisionStaffIdentity(String email, String fullName, String rawPassword) {
        if (!isFirebaseAvailable()) {
            log.warn("[FIREBASE_STAFF] FirebaseApp is not initialized; skipping remote Firebase user creation for {}", email);
            return null;
        }

        FirebaseAuth auth = FirebaseAuth.getInstance();
        try {
            UserRecord existing = auth.getUserByEmail(email);
            if (existing != null) {
                throw new BadRequestException("An authentication identity already exists for email: " + email);
            }
        } catch (FirebaseAuthException ex) {
            String code = ex.getAuthErrorCode() != null ? ex.getAuthErrorCode().name() : "";
            if (!"USER_NOT_FOUND".equalsIgnoreCase(code)) {
                log.warn("[FIREBASE_STAFF] Failed checking existing Firebase identity [{}]: {}", code, ex.getMessage());
                throw new BadRequestException("Unable to verify Firebase authentication availability for staff account.");
            }
        }

        try {
            UserRecord.CreateRequest createReq = new UserRecord.CreateRequest()
                    .setEmail(email)
                    .setDisplayName(fullName)
                    .setEmailVerified(false)
                    .setDisabled(false);
            if (rawPassword != null && rawPassword.length() >= 8) {
                createReq.setPassword(rawPassword);
            }
            UserRecord created = auth.createUser(createReq);
            log.info("[FIREBASE_STAFF] Created Firebase Auth user {} for staff email {}", created.getUid(), email);
            return new ProvisionResult(created.getUid(), true);
        } catch (FirebaseAuthException ex) {
            log.error("[FIREBASE_STAFF] Failed creating Firebase Auth user for {}: {}", email, ex.getMessage());
            throw new BadRequestException("Failed to provision Firebase authentication identity: " + ex.getMessage());
        }
    }

    public String syncActivationPasswordAndVerify(String currentUid, String email, String fullName, String newPassword) {
        if (!isFirebaseAvailable()) {
            return currentUid;
        }
        FirebaseAuth auth = FirebaseAuth.getInstance();
        try {
            UserRecord record = null;
            if (currentUid != null && !currentUid.isBlank()) {
                try {
                    record = auth.getUser(currentUid);
                } catch (FirebaseAuthException ignored) {
                }
            }
            if (record == null && email != null && !email.isBlank()) {
                try {
                    record = auth.getUserByEmail(email);
                } catch (FirebaseAuthException ignored) {
                }
            }
            if (record != null) {
                UserRecord.UpdateRequest updateReq = new UserRecord.UpdateRequest(record.getUid())
                        .setEmailVerified(true)
                        .setDisabled(false);
                if (fullName != null && !fullName.isBlank()) {
                    updateReq.setDisplayName(fullName);
                }
                if (newPassword != null && newPassword.length() >= 8) {
                    updateReq.setPassword(newPassword);
                }
                UserRecord updated = auth.updateUser(updateReq);
                return updated.getUid();
            } else if (email != null && !email.isBlank()) {
                UserRecord.CreateRequest createReq = new UserRecord.CreateRequest()
                        .setEmail(email)
                        .setEmailVerified(true)
                        .setDisabled(false);
                if (fullName != null && !fullName.isBlank()) {
                    createReq.setDisplayName(fullName);
                }
                if (newPassword != null && newPassword.length() >= 8) {
                    createReq.setPassword(newPassword);
                }
                UserRecord created = auth.createUser(createReq);
                return created.getUid();
            }
        } catch (FirebaseAuthException ex) {
            log.error("[FIREBASE_STAFF] Failed syncing activated staff credentials to Firebase for {}: {}", email, ex.getMessage());
            throw new BadRequestException("Unable to synchronize staff password with Firebase Authentication: " + ex.getMessage());
        }
        return currentUid;
    }

    public void syncAccountStatus(String firebaseUid, boolean disabled) {
        if (!isFirebaseAvailable() || firebaseUid == null || firebaseUid.isBlank()) {
            return;
        }
        try {
            FirebaseAuth.getInstance().updateUser(new UserRecord.UpdateRequest(firebaseUid).setDisabled(disabled));
        } catch (FirebaseAuthException ex) {
            log.warn("[FIREBASE_STAFF] Could not sync disabled={} for Firebase UID {}: {}", disabled, firebaseUid, ex.getMessage());
        }
    }

    public void deleteIdentityQuietly(String uid) {
        if (!isFirebaseAvailable() || uid == null || uid.isBlank()) {
            return;
        }
        try {
            FirebaseAuth.getInstance().deleteUser(uid);
            log.info("[FIREBASE_STAFF] Rolled back orphaned Firebase Auth user {}", uid);
        } catch (Exception ex) {
            log.error("[FIREBASE_STAFF] Failed compensating delete for Firebase UID {}: {}", uid, ex.getMessage());
        }
    }
}
