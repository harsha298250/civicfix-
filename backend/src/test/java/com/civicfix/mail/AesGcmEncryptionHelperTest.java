package com.civicfix.mail;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AesGcmEncryptionHelperTest {

    private static final String TEST_KEY_K1 = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    private static final String TEST_KEY_K2 = "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210";
    private static final String TEST_LEGACY_KEY = "1111222233334444555566667777888811112222333344445555666677778888";

    private AesGcmEncryptionHelper helper;

    @BeforeEach
    void setUp() {
        helper = new AesGcmEncryptionHelper("k1", TEST_KEY_K1, true);
    }

    @Test
    @DisplayName("Encrypt produces versioned envelope matching cf$v1$k1$<Base64>")
    void testVersionedEnvelopeFormat() {
        String original = "https://civicfix.org/reset-password?token=secret_12345";
        String encrypted = helper.encrypt(original);

        assertNotNull(encrypted);
        assertTrue(encrypted.startsWith("cf$v1$k1$"), "Ciphertext must begin with version and active key ID");

        String[] parts = encrypted.split("\\$");
        assertEquals(4, parts.length, "Envelope must have 4 segments: cf, v1, keyId, base64");
        assertEquals("cf", parts[0]);
        assertEquals("v1", parts[1]);
        assertEquals("k1", parts[2]);
        assertDoesNotThrow(() -> Base64.getDecoder().decode(parts[3]), "Remainder must be valid Base64");
    }

    @Test
    @DisplayName("Encrypt and decrypt roundtrip restores original plaintext")
    void testEncryptDecryptRoundtrip() {
        String original = "https://civicfix.org/verify-email?token=token_abc_xyz";
        String encrypted = helper.encrypt(original);

        assertNotEquals(original, encrypted);
        String decrypted = helper.decrypt(encrypted);
        assertEquals(original, decrypted);
    }

    @Test
    @DisplayName("Subsequent encryptions use fresh random IVs producing distinct ciphertexts")
    void testFreshIvPerEncryption() {
        String plaintext = "UniqueEntropyCheck";
        String enc1 = helper.encrypt(plaintext);
        String enc2 = helper.encrypt(plaintext);

        assertNotEquals(enc1, enc2);
        assertEquals(plaintext, helper.decrypt(enc1));
        assertEquals(plaintext, helper.decrypt(enc2));
    }

    @Test
    @DisplayName("Multi-key registry supports decrypting ciphertexts created with secondary key k2")
    void testMultiKeyRotationSupport() {
        Map<String, javax.crypto.SecretKey> registry = Map.of(
                "k1", new SecretKeySpec(HexFormat.of().parseHex(TEST_KEY_K1), "AES"),
                "k2", new SecretKeySpec(HexFormat.of().parseHex(TEST_KEY_K2), "AES")
        );

        AesGcmEncryptionHelper writerK2 = new AesGcmEncryptionHelper("k2", registry, false);
        String ciphertextK2 = writerK2.encrypt("PayloadEncryptedWithK2");
        assertTrue(ciphertextK2.startsWith("cf$v1$k2$"));

        // Reader configured with activeKey=k1 but knowing k2 in registry
        AesGcmEncryptionHelper readerK1 = new AesGcmEncryptionHelper("k1", registry, false);
        String decrypted = readerK1.decrypt(ciphertextK2);
        assertEquals("PayloadEncryptedWithK2", decrypted);
    }

    @Test
    @DisplayName("Unknown key identifier throws IllegalArgumentException safely")
    void testUnknownKeyIdRejection() {
        String forgedCiphertext = "cf$v1$unknownKeyId$dGVzdF9wYXlsb2FkX2Jhc2U2NA==";
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> helper.decrypt(forgedCiphertext));
        assertTrue(ex.getMessage().contains("Unknown or unapproved encryption key identifier"));
    }

    @Test
    @DisplayName("Unsupported version prefix throws IllegalArgumentException safely")
    void testUnsupportedVersionRejection() {
        String unsupported = "cf$v2$k1$dGVzdF9wYXlsb2FkX2Jhc2U2NA==";
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> helper.decrypt(unsupported));
        assertTrue(ex.getMessage().contains("Unsupported ciphertext envelope version"));
    }

    @Test
    @DisplayName("Malformed Base64 payload in envelope throws IllegalArgumentException")
    void testMalformedBase64Rejection() {
        String malformed = "cf$v1$k1$not_valid_base64_payload!@#$";
        assertThrows(IllegalArgumentException.class, () -> helper.decrypt(malformed));
    }

    @Test
    @DisplayName("Payload shorter than 28 bytes (IV + Tag) throws IllegalArgumentException")
    void testTruncatedPayloadRejection() {
        // 10 bytes encoded in Base64
        String shortBase64 = Base64.getEncoder().encodeToString("1234567890".getBytes(StandardCharsets.UTF_8));
        String truncated = "cf$v1$k1$" + shortBase64;
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> helper.decrypt(truncated));
        assertTrue(ex.getMessage().contains("Ciphertext buffer too short"));
    }

    @Test
    @DisplayName("Tampered ciphertext causes GCM authentication tag verification failure")
    void testTamperedCiphertextTagFailure() {
        String encrypted = helper.encrypt("SensitiveTokenPayload");
        String[] parts = encrypted.split("\\$");
        byte[] rawBytes = Base64.getDecoder().decode(parts[3]);

        // Tamper with the last byte (authentication tag)
        rawBytes[rawBytes.length - 1] ^= 0x55;
        String tamperedEnvelope = "cf$v1$k1$" + Base64.getEncoder().encodeToString(rawBytes);

        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> helper.decrypt(tamperedEnvelope));
        assertTrue(ex.getMessage().contains("Failed to decrypt or authenticate outbox data"));
    }

    @Test
    @DisplayName("Tampered IV causes GCM authentication tag verification failure")
    void testTamperedIvTagFailure() {
        String encrypted = helper.encrypt("SensitiveTokenPayload");
        String[] parts = encrypted.split("\\$");
        byte[] rawBytes = Base64.getDecoder().decode(parts[3]);

        // Tamper with the first byte (IV)
        rawBytes[0] ^= 0xFF;
        String tamperedEnvelope = "cf$v1$k1$" + Base64.getEncoder().encodeToString(rawBytes);

        assertThrows(IllegalStateException.class, () -> helper.decrypt(tamperedEnvelope));
    }

    @Test
    @DisplayName("Legacy unversioned ciphertext can be decrypted when allowLegacyDecrypt is true")
    void testLegacyCiphertextDecryptionAllowed() {
        // Create raw unversioned AES-GCM ciphertext using the legacy key
        AesGcmEncryptionHelper legacyWriter = new AesGcmEncryptionHelper("k1", TEST_LEGACY_KEY, true);
        String versioned = legacyWriter.encrypt("LegacyDataContent");
        String rawBase64 = versioned.substring("cf$v1$k1$".length());

        // Reader with legacy decryption enabled and legacy key registered
        AesGcmEncryptionHelper readerWithLegacy = new AesGcmEncryptionHelper(
                "k1", TEST_KEY_K1, "", true, TEST_LEGACY_KEY
        );

        String decrypted = readerWithLegacy.decrypt(rawBase64);
        assertEquals("LegacyDataContent", decrypted);
    }

    @Test
    @DisplayName("Legacy unversioned ciphertext is rejected when allowLegacyDecrypt is false")
    void testLegacyCiphertextRejectedWhenDisabled() {
        AesGcmEncryptionHelper strictReader = new AesGcmEncryptionHelper("k1", TEST_KEY_K1, false);
        String rawBase64 = "YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXoxMjM0NTY=";

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> strictReader.decrypt(rawBase64));
        assertTrue(ex.getMessage().contains("Unversioned legacy ciphertext is not permitted"));
    }

    @Test
    @DisplayName("Application fails fast at startup if active encryption key is missing or invalid")
    void testFailFastOnMissingOrInvalidActiveKey() {
        // Missing key
        assertThrows(IllegalStateException.class, () -> new AesGcmEncryptionHelper("k1", "", false));
        assertThrows(IllegalStateException.class, () -> new AesGcmEncryptionHelper("k1", (String) null, false));

        // Short key (e.g. 32 hex chars instead of 64)
        assertThrows(IllegalStateException.class, () -> new AesGcmEncryptionHelper("k1", "0123456789abcdef0123456789abcdef", false));
    }

    @Test
    @DisplayName("Null or blank input handling returns null gracefully without exception")
    void testNullOrBlankHandling() {
        assertNull(helper.encrypt(null));
        assertNull(helper.decrypt(null));
        assertNull(helper.decrypt("   "));
    }

    @Test
    @DisplayName("Spring property and alias constructor binding resolves multi-key hierarchy properly")
    void testHierarchicalPropertyAndAliasConstructorBinding() {
        AesGcmEncryptionHelper springConfigured = new AesGcmEncryptionHelper(
                "k1",
                TEST_KEY_K1,
                TEST_KEY_K2,
                true,
                TEST_LEGACY_KEY
        );

        // Verify active key encryption
        String encrypted = springConfigured.encrypt("ConfidentialToken");
        assertTrue(encrypted.startsWith("cf$v1$k1$"));
        assertEquals("ConfidentialToken", springConfigured.decrypt(encrypted));

        // Verify secondary key rotation lookup
        AesGcmEncryptionHelper k2Helper = new AesGcmEncryptionHelper("k2", TEST_KEY_K2, false);
        String k2Encrypted = k2Helper.encrypt("TokenWithK2");
        assertEquals("TokenWithK2", springConfigured.decrypt(k2Encrypted));

        // Verify legacy decrypt supported with configured legacy key
        String legacyVersioned = new AesGcmEncryptionHelper("legacy", TEST_LEGACY_KEY, true).encrypt("LegacyToken");
        String rawLegacyCiphertext = legacyVersioned.substring("cf$v1$legacy$".length());
        assertEquals("LegacyToken", springConfigured.decrypt(rawLegacyCiphertext));
    }

    @Test
    @DisplayName("Production strict configuration rejects legacy unversioned ciphertexts")
    void testProductionStrictConfigurationRejectsLegacy() {
        AesGcmEncryptionHelper prodHelper = new AesGcmEncryptionHelper(
                "k1",
                TEST_KEY_K1,
                null,
                false, // allowLegacyDecrypt = false in production
                null
        );

        String rawLegacy = "YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXoxMjM0NTY=";
        assertThrows(IllegalArgumentException.class, () -> prodHelper.decrypt(rawLegacy));
    }
}
