package com.civicfix.mail;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * AesGcmEncryptionHelper
 *
 * Implements hardened, versioned authenticated symmetric encryption (AES-256-GCM)
 * for sensitive tokens stored at rest in the PostgreSQL email outbox.
 *
 * Envelope Format:
 * cf$v1$<keyId>$<Base64(12-byte IV + ciphertext + 16-byte authentication tag)>
 *
 * Security specifications:
 * - Cipher: AES/GCM/NoPadding
 * - Key length: 256 bits (32 bytes = 64 hex characters)
 * - IV: 96-bit (12 bytes) cryptographically secure random nonce generated per encryption
 * - Tag length: 128 bits (16 bytes)
 * - Key registry supporting active key ID and zero-downtime key rotation
 * - Zero hardcoded fallback keys; fails fast at startup if active key is missing
 * - Backward-compatible decryption for supported legacy unversioned ciphertext
 */
@Component
public class AesGcmEncryptionHelper {

    private static final Logger log = LoggerFactory.getLogger(AesGcmEncryptionHelper.class);
    private static final String ALGORITHM = "AES";
    private static final String CIPHER_TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_IV_LENGTH_BYTES = 12; // 96 bits
    private static final int GCM_TAG_LENGTH_BITS = 128; // 16 bytes
    private static final int MIN_ENCRYPTED_PAYLOAD_BYTES = GCM_IV_LENGTH_BYTES + (GCM_TAG_LENGTH_BITS / 8); // 28 bytes

    public static final String ENVELOPE_PREFIX = "cf$v1$";
    public static final String DEFAULT_ACTIVE_KEY_ID = "k1";

    private final String activeKeyId;
    private final Map<String, SecretKey> keyRegistry = new ConcurrentHashMap<>();
    private final boolean allowLegacyDecrypt;
    private final SecureRandom secureRandom = new SecureRandom();

    /**
     * Default constructor for Spring injection with property resolution.
     */
    @Autowired
    public AesGcmEncryptionHelper(
            @Value("${civicfix.encryption.active-key-id:${civicfix.outbox.encryption.active-key-id:${CIVICFIX_ENCRYPTION_ACTIVE_KEY_ID:${CIVICFIX_OUTBOX_ENCRYPTION_ACTIVE_KEY_ID:${CIVICFIX_ACTIVE_KEY_ID:k1}}}}}") String activeKeyId,
            @Value("${civicfix.encryption.keys.k1:${civicfix.encryption.key-k1:${civicfix.outbox.encryption.keys.k1:${civicfix.outbox.encryption.key-k1:${civicfix.outbox.encryption-key:${CIVICFIX_ENCRYPTION_KEY_K1:${CIVICFIX_OUTBOX_AES_KEY:${CIVICFIX_OUTBOX_ENCRYPTION_KEY:}}}}}}}}") String k1Hex,
            @Value("${civicfix.encryption.keys.k2:${civicfix.encryption.key-k2:${civicfix.outbox.encryption.keys.k2:${civicfix.outbox.encryption.key-k2:${CIVICFIX_ENCRYPTION_KEY_K2:${CIVICFIX_OUTBOX_KEY_K2:}}}}}}") String k2Hex,
            @Value("${civicfix.encryption.allow-legacy-decrypt:${civicfix.outbox.encryption.allow-legacy-decrypt:${CIVICFIX_ENCRYPTION_ALLOW_LEGACY_DECRYPT:${CIVICFIX_OUTBOX_ALLOW_LEGACY_DECRYPT:${CIVICFIX_ALLOW_LEGACY_DECRYPT:false}}}}}") boolean allowLegacyDecrypt,
            @Value("${civicfix.encryption.legacy-key:${civicfix.outbox.encryption.legacy-key:${CIVICFIX_LEGACY_DECRYPT_KEY:}}}") String legacyHex) {
        
        this.activeKeyId = (activeKeyId != null && !activeKeyId.isBlank()) ? activeKeyId.trim() : DEFAULT_ACTIVE_KEY_ID;
        this.allowLegacyDecrypt = allowLegacyDecrypt;

        registerKeyIfValid("k1", k1Hex);
        registerKeyIfValid("k2", k2Hex);
        registerKeyIfValid("legacy", legacyHex);

        validateActiveKey();
    }

    /**
     * Constructor for direct programmatic initialization with a single key.
     */
    public AesGcmEncryptionHelper(String hexKey) {
        this(DEFAULT_ACTIVE_KEY_ID, hexKey, false);
    }

    /**
     * Constructor for programmatic initialization with a specified active key ID and hex key.
     */
    public AesGcmEncryptionHelper(String activeKeyId, String hexKey, boolean allowLegacyDecrypt) {
        this.activeKeyId = (activeKeyId != null && !activeKeyId.isBlank()) ? activeKeyId.trim() : DEFAULT_ACTIVE_KEY_ID;
        this.allowLegacyDecrypt = allowLegacyDecrypt;
        registerKeyIfValid(this.activeKeyId, hexKey);
        validateActiveKey();
    }

    /**
     * Constructor for programmatic key registry injection (e.g. multi-key rotation tests).
     */
    public AesGcmEncryptionHelper(String activeKeyId, Map<String, SecretKey> registry, boolean allowLegacyDecrypt) {
        this.activeKeyId = (activeKeyId != null && !activeKeyId.isBlank()) ? activeKeyId.trim() : DEFAULT_ACTIVE_KEY_ID;
        this.allowLegacyDecrypt = allowLegacyDecrypt;
        if (registry != null) {
            this.keyRegistry.putAll(registry);
        }
        validateActiveKey();
    }

    @PostConstruct
    public void init() {
        validateActiveKey();
        log.info("[OUTBOX_ENCRYPTION] Initialized successfully. Active key ID: '{}'. Registered keys: {}. Legacy decrypt allowed: {}",
                activeKeyId, keyRegistry.keySet(), allowLegacyDecrypt);
    }

    private void registerKeyIfValid(String keyId, String hexKey) {
        if (hexKey != null && !hexKey.trim().isEmpty()) {
            String trimmed = hexKey.trim();
            if (trimmed.length() == 64) {
                try {
                    byte[] keyBytes = HexFormat.of().parseHex(trimmed);
                    this.keyRegistry.put(keyId, new SecretKeySpec(keyBytes, ALGORITHM));
                } catch (IllegalArgumentException ex) {
                    log.warn("[OUTBOX_ENCRYPTION] Failed to parse hex key for keyId '{}': invalid hex string.", keyId);
                }
            } else {
                log.warn("[OUTBOX_ENCRYPTION] Key '{}' has invalid length ({} hex characters; expected 64).", keyId, trimmed.length());
            }
        }
    }

    private void validateActiveKey() {
        if (!keyRegistry.containsKey(activeKeyId)) {
            String errorMsg = String.format(
                    "CRITICAL: Active encryption key '%s' is not registered or invalid! " +
                    "A valid 256-bit (64 hex characters) key is strictly required. Application refusing to start.",
                    activeKeyId);
            log.error("[OUTBOX_ENCRYPTION] {}", errorMsg);
            throw new IllegalStateException(errorMsg);
        }
    }

    public String getActiveKeyId() {
        return activeKeyId;
    }

    public Set<String> getRegisteredKeyIds() {
        return Collections.unmodifiableSet(keyRegistry.keySet());
    }

    /**
     * Encrypts plaintext string using AES-256-GCM with a fresh random IV and wraps
     * it into the versioned envelope: cf$v1$<keyId>$<Base64>
     *
     * @param plaintext Sensitive data to encrypt
     * @return Versioned ciphertext envelope string
     */
    public String encrypt(String plaintext) {
        if (plaintext == null) {
            return null;
        }

        SecretKey activeKey = keyRegistry.get(activeKeyId);
        if (activeKey == null) {
            throw new IllegalStateException("Active encryption key '" + activeKeyId + "' is not available in registry.");
        }

        try {
            byte[] iv = new byte[GCM_IV_LENGTH_BYTES];
            secureRandom.nextBytes(iv);

            Cipher cipher = Cipher.getInstance(CIPHER_TRANSFORMATION);
            GCMParameterSpec spec = new GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv);
            cipher.init(Cipher.ENCRYPT_MODE, activeKey, spec);

            byte[] cipherTextWithTag = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));

            ByteBuffer byteBuffer = ByteBuffer.allocate(iv.length + cipherTextWithTag.length);
            byteBuffer.put(iv);
            byteBuffer.put(cipherTextWithTag);

            String base64Payload = Base64.getEncoder().encodeToString(byteBuffer.array());
            return ENVELOPE_PREFIX + activeKeyId + "$" + base64Payload;
        } catch (Exception ex) {
            log.error("[OUTBOX_ENCRYPTION] Encryption failed with active key '{}'", activeKeyId);
            throw new IllegalStateException("Failed to encrypt sensitive outbox data", ex);
        }
    }

    /**
     * Decrypts ciphertext envelope. Supports both versioned cf$v1$<keyId>$<Base64>
     * and backward-compatible legacy raw Base64 when allowed.
     *
     * @param envelope Ciphertext envelope string
     * @return Decrypted UTF-8 plaintext string
     */
    public String decrypt(String envelope) {
        if (envelope == null || envelope.trim().isEmpty()) {
            return null;
        }

        String trimmed = envelope.trim();

        // 1. Versioned Envelope: cf$v1$<keyId>$<Base64>
        if (trimmed.startsWith(ENVELOPE_PREFIX)) {
            String remainder = trimmed.substring(ENVELOPE_PREFIX.length());
            int delimiterIdx = remainder.indexOf('$');
            if (delimiterIdx <= 0) {
                log.error("[OUTBOX_ENCRYPTION] Malformed versioned envelope structure: missing keyId delimiter.");
                throw new IllegalArgumentException("Malformed ciphertext envelope: missing keyId delimiter");
            }

            String keyId = remainder.substring(0, delimiterIdx);
            String base64Payload = remainder.substring(delimiterIdx + 1);

            SecretKey key = keyRegistry.get(keyId);
            if (key == null) {
                log.error("[OUTBOX_ENCRYPTION] Unknown or unapproved encryption key identifier: '{}'", keyId);
                throw new IllegalArgumentException("Unknown or unapproved encryption key identifier: " + keyId);
            }

            return doAesGcmDecrypt(base64Payload, key, keyId);
        }

        // 2. Unsupported Version Check
        if (trimmed.startsWith("cf$")) {
            log.error("[OUTBOX_ENCRYPTION] Unsupported ciphertext envelope version prefix in '{}'", trimmed.substring(0, Math.min(trimmed.length(), 10)));
            throw new IllegalArgumentException("Unsupported ciphertext envelope version");
        }

        // 3. Legacy Unversioned Raw Base64
        if (allowLegacyDecrypt) {
            SecretKey fallbackKey = keyRegistry.containsKey("legacy") ? keyRegistry.get("legacy") : keyRegistry.get(activeKeyId);
            if (fallbackKey == null) {
                throw new IllegalStateException("Legacy decryption is enabled but no legacy decryption key is available.");
            }
            log.debug("[OUTBOX_ENCRYPTION] Attempting backward-compatible legacy decryption on unversioned ciphertext.");
            return doAesGcmDecrypt(trimmed, fallbackKey, "legacy");
        }

        log.error("[OUTBOX_ENCRYPTION] Unversioned legacy ciphertext encountered but legacy decryption is disabled.");
        throw new IllegalArgumentException("Unversioned legacy ciphertext is not permitted");
    }

    private String doAesGcmDecrypt(String base64Payload, SecretKey key, String keyIdentifier) {
        try {
            byte[] decoded;
            try {
                decoded = Base64.getDecoder().decode(base64Payload.trim());
            } catch (IllegalArgumentException ex) {
                log.error("[OUTBOX_ENCRYPTION] Invalid Base64 payload encoding for keyId '{}'", keyIdentifier);
                throw new IllegalArgumentException("Ciphertext payload is not valid Base64", ex);
            }

            if (decoded.length < MIN_ENCRYPTED_PAYLOAD_BYTES) {
                log.error("[OUTBOX_ENCRYPTION] Ciphertext byte buffer too short ({} bytes; min required is {})",
                        decoded.length, MIN_ENCRYPTED_PAYLOAD_BYTES);
                throw new IllegalArgumentException("Ciphertext buffer too short for AES-GCM verification");
            }

            ByteBuffer byteBuffer = ByteBuffer.wrap(decoded);
            byte[] iv = new byte[GCM_IV_LENGTH_BYTES];
            byteBuffer.get(iv);

            byte[] cipherTextWithTag = new byte[byteBuffer.remaining()];
            byteBuffer.get(cipherTextWithTag);

            Cipher cipher = Cipher.getInstance(CIPHER_TRANSFORMATION);
            GCMParameterSpec spec = new GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv);
            cipher.init(Cipher.DECRYPT_MODE, key, spec);

            byte[] plainBytes = cipher.doFinal(cipherTextWithTag);
            return new String(plainBytes, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("[OUTBOX_ENCRYPTION] Decryption/verification failed for keyId '{}'", keyIdentifier);
            throw new IllegalStateException("Failed to decrypt or authenticate outbox data", ex);
        }
    }
}
