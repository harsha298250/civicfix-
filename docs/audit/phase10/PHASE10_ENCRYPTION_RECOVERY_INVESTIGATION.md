# CIVICFIX — PRODUCTION ENCRYPTION RECOVERY INVESTIGATION

**Date:** 2026-12-05  
**Commits Compared:** `94718f67858bdf1908547b003ae15235f5b8038d` *(prior live)* -> `be0c51c6c782e36909c7fc82f4988617208a024d` *(target)*  
**Scope:** Read-only source & compatibility investigation (`0` keys revealed, `0` DB/Render/Git changes, `0` deployments)

---

## A. Source Investigation

### 1. Exact Fallback Logic in `94718f6`
- In `94718f6`, `AesGcmEncryptionHelper` accepted `@Value("${civicfix.outbox.encryption-key:${CIVICFIX_OUTBOX_ENCRYPTION_KEY:}}") String hexKey`.
- Because `CIVICFIX_OUTBOX_ENCRYPTION_KEY` was absent in Render, `94718f6` logged a warning and derived a **deterministic hardcoded 32-byte UTF-8 development fallback key** (`SecretKeySpec`, AES-256-GCM) *(exact key literal intentionally omitted for security)*.

### 2. All Encryption & Decryption Code in `be0c51c`
Exhaustive scan across `backend/src/main/java` for `.encrypt(`, `.decrypt(`, `AesGcmEncryptionHelper`, `Cipher.getInstance`, and `SecretKeySpec`:
- **[AesGcmEncryptionHelper.java](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/backend/src/main/java/com/civicfix/mail/AesGcmEncryptionHelper.java):** Only AES-256-GCM component in the codebase.
- **[EmailOutboxService.java](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/backend/src/main/java/com/civicfix/mail/EmailOutboxService.java#L179-L189):** Only caller of `encrypt()` and `decrypt()`.
- **[PdfReceiptService.java](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/backend/src/main/java/com/civicfix/complaint/PdfReceiptService.java#L279):** Uses `HmacSHA256` (`CIVICFIX_RECEIPT_HMAC_SECRET`) for stateless receipt verification; stores no AES-GCM ciphertext.

### 3. Persisted Ciphertext Storage Locations
**Only one database column in the entire application stores AES-GCM ciphertext:**
- **`email_outbox.payload_json`** (`TEXT`), specifically JSON fields:
  - `resetUrlEncrypted` (password reset links)
  - `verificationUrlEncrypted` (email verification links)
  - `rawTokenEncrypted` (staff activation tokens)
- `decrypt()` is invoked in `EmailOutboxService.resolveDecryptedField` ([EmailOutboxService.java](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/backend/src/main/java/com/civicfix/mail/EmailOutboxService.java#L499-L503)) only when rendering outbound emails for active outbox jobs. No other tables, complaint columns, or S3 objects store AES-GCM ciphertext.

### 4. Format Produced & Accepted by Each Version
| Version | Output Format Produced | Formats Accepted on `decrypt()` |
|---|---|---|
| **`94718f6`** | Unversioned raw Base64 (`[12-byte IV][ciphertext + 16-byte GCM tag]`) | Unversioned raw Base64 only |
| **`be0c51c`** | Versioned envelope `cf$v1$<keyId>$<Base64(12-byte IV + ciphertext + 16-byte tag)>` | `cf$v1$<keyId>$<Base64>` (via `keyRegistry`); unversioned raw Base64 **only** when `allowLegacyDecrypt=true` |

### 5 & 6. Compatibility of Previous Fallback Key & Effect of `allow-legacy-decrypt=false`
- [application-prod.yml](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/backend/src/main/resources/application-prod.yml#L65) hardcodes `civicfix.encryption.allow-legacy-decrypt: false` and `civicfix.outbox.encryption.allow-legacy-decrypt: false` (no env-var override in `application-prod.yml`).
- Consequently, **`be0c51c` in `prod` profile CANNOT decrypt unversioned raw Base64 ciphertext written by `94718f6` — even if the old fallback key were registered**. Attempting to decrypt an unversioned `94718f6` payload throws `IllegalArgumentException("Unversioned legacy ciphertext is not permitted")`.

---

## B. Database Investigation (`neondb` Read-Only Status)

- **Workspace Access Status:** **`BLOCKED — NO LIVE DB ACCESS`** (`DevToolsActivePort=False`, no `DATABASE_URL`/`NEON_*`/`PGHOST` env vars, no `psql`/`neonctl`).
- **Required Read-Only SQL Checks in Neon Console (`civicfix-production` / `neondb`):**
  ```sql
  SELECT status,
         COUNT(*) AS row_count,
         COUNT(*) FILTER (WHERE payload_json LIKE '%cf$v1$%') AS v1_rows,
         COUNT(*) FILTER (
             WHERE payload_json LIKE '%resetUrlEncrypted%'
                OR payload_json LIKE '%verificationUrlEncrypted%'
                OR payload_json LIKE '%rawTokenEncrypted%'
         ) AS encrypted_token_rows
  FROM email_outbox
  GROUP BY status
  ORDER BY status;
  ```
- **Interpretation:** Only `PENDING`, `FAILED`, or `PROCESSING` rows with `encrypted_token_rows > 0` and `v1_rows = 0` would ever be passed to `encryptionHelper.decrypt()`. Already-`SENT`/`DELIVERED`/`SUPPRESSED` rows are never decrypted during normal operation.

---

## C. Recovery Recommendation

1. **Recoverability of Original Key:** The `94718f6` key is deterministically known in `94718f6` source, **but must NOT be reused in production** (it is a hardcoded dev string in public Git history, and `allow-legacy-decrypt=false` in `prod` blocks decrypting unversioned `94718f6` payloads anyway).
2. **Introducing a New `k1` Key:** Because `email_outbox.payload_json` is the sole AES-GCM ciphertext location and stores only short-lived email action tokens, provisioning a fresh 64-hex `CIVICFIX_ENCRYPTION_KEY_K1` causes **zero data loss** as long as there are `0` active (`PENDING`/`FAILED`/`PROCESSING`) `94718f6` encrypted rows (or those expired token emails are allowed to be re-requested).
3. **Compatibility Migration / Re-encryption:** **Not required** unless active (`PENDING`/`FAILED`) unversioned encrypted outbox rows exist and must be delivered rather than expired.
4. **Exact Render Environment Variables & Formats:**
   - **`CIVICFIX_ENCRYPTION_KEY_K1`** *(Required)*: Exactly **64 hexadecimal characters** (`[0-9a-fA-F]{64}`, 256-bit AES key; e.g., generated locally via `openssl rand -hex 32` without logging).
   - **`CIVICFIX_ENCRYPTION_ACTIVE_KEY_ID`** *(Optional)*: `k1` *(defaults to `k1`)*.
   - **`CIVICFIX_ENCRYPTION_KEY_K2`** *(Optional)*: Exactly **64 hex characters** only if rotating keys later.
5. **GO / NO-GO Decision:**
   - **Current Status:** **`NO-GO` until the read-only `email_outbox` query above is verified in `neondb` and `CIVICFIX_ENCRYPTION_KEY_K1` is set on Render.**
   - **Becomes `GO` immediately** once:
     1. `neondb` confirms `0` active (`PENDING`/`FAILED`/`PROCESSING`) unversioned encrypted `email_outbox` rows (or owner accepts their expiry), AND
     2. A freshly generated 64-hex key is configured as `CIVICFIX_ENCRYPTION_KEY_K1` on `civicfix-backend` alongside `SPRING_FLYWAY_ENABLED=true`, `SPRING_FLYWAY_TARGET=34`, and `SPRING_JPA_HIBERNATE_DDL_AUTO=validate`.
