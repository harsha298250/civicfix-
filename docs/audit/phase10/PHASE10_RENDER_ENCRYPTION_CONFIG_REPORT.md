# CIVICFIX — RENDER ENCRYPTION CONFIGURATION STARTUP FIX REPORT

**Date:** 2026-12-01  
**Commit Inspected:** `be0c51c6c782e36909c7fc82f4988617208a024d` (compared against `94718f67858bdf1908547b003ae15235f5b8038d`)  
**Scope:** Read-only root-cause analysis and exact Render configuration remediation (`0` secrets modified, `0` deployments executed)

---

## 1. Root Cause of Startup Failure

`AesGcmEncryptionHelper` ([AesGcmEncryptionHelper.java](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/backend/src/main/java/com/civicfix/mail/AesGcmEncryptionHelper.java#L60-L138)) enforces fail-fast AES-256-GCM key validation on startup:
- `activeKeyId` defaults to `k1`.
- `k1` must be registered in `keyRegistry` as an exact **64-character hexadecimal string** (`256 bits / 32 bytes`).
- In `be0c51c`, [application-prod.yml](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/backend/src/main/resources/application-prod.yml#L58-L80) binds:
  - `civicfix.encryption.keys.k1` -> `${CIVICFIX_ENCRYPTION_KEY_K1:${CIVICFIX_OUTBOX_AES_KEY:}}`
  - `civicfix.encryption.keys.k2` -> `${CIVICFIX_ENCRYPTION_KEY_K2:}`
  - `civicfix.encryption.active-key-id` -> `${CIVICFIX_ENCRYPTION_ACTIVE_KEY_ID:${CIVICFIX_OUTBOX_ENCRYPTION_ACTIVE_KEY_ID:${CIVICFIX_ACTIVE_KEY_ID:k1}}}`
- **Why `94718f6` started while `be0c51c` failed:** In `94718f6`, `AesGcmEncryptionHelper` read `CIVICFIX_OUTBOX_ENCRYPTION_KEY` (single-key) and fell back to a hardcoded dev string if unset. In `be0c51c`, `application-prod.yml` resolves `civicfix.encryption.keys.k1` to `""` when `CIVICFIX_ENCRYPTION_KEY_K1` and `CIVICFIX_OUTBOX_AES_KEY` are unset, which shadows `AesGcmEncryptionHelper`'s fallback to `CIVICFIX_OUTBOX_ENCRYPTION_KEY`.

---

## 2. Exact Render Environment Variables & Expected Formats

The application expects an **active key ID + keyed map (`k1`, optional `k2`)**:

| Render Env Var | Required? | Expected Format / Value | Notes |
|---|---|---|---|
| **`CIVICFIX_ENCRYPTION_KEY_K1`** *(or `CIVICFIX_OUTBOX_AES_KEY`)* | **Required** | **Exactly 64 hex characters** (`[0-9a-fA-F]{64}`, no `0x`, no quotes/spaces) | Registers key `k1` (`256-bit` AES key). |
| **`CIVICFIX_ENCRYPTION_ACTIVE_KEY_ID`** | Optional | `k1` *(default)* or `k2` | Defaults to `k1` if omitted. |
| **`CIVICFIX_ENCRYPTION_KEY_K2`** | Optional | **Exactly 64 hex characters** when rotating | Only needed for zero-downtime key rotation (`k1 -> k2`). |

*(Local `.env.example` and `backend/.env.example` do not currently list `CIVICFIX_ENCRYPTION_KEY_K1`; `application-test.yml` uses a 64-hex test fixture.)*

---

## 3. Persisted Ciphertext Compatibility & Safe Correction Steps

`EmailOutboxService` encrypts `email_outbox.payload_json` using `AesGcmEncryptionHelper` (`cf$v1$<keyId>$<Base64>` in `be0c51c`; unversioned raw Base64 in `94718f6`, with `allow-legacy-decrypt: false` in `application-prod.yml`).

1. **Check Render Environment First:** If `CIVICFIX_OUTBOX_ENCRYPTION_KEY` is already configured on `civicfix-backend` (and is 64 hex chars), set **`CIVICFIX_ENCRYPTION_KEY_K1`** to that **exact same value** rather than generating a new key.
2. **Check `email_outbox` in `neondb` (Read-Only) Before Generating Any New Key:**
   ```sql
   SELECT COUNT(*) AS total_outbox,
          COUNT(*) FILTER (WHERE status IN ('PENDING', 'FAILED', 'PROCESSING')) AS active_outbox,
          COUNT(*) FILTER (WHERE payload_json LIKE 'cf$v1$%') AS v1_envelopes
   FROM email_outbox;
   ```
   - If `CIVICFIX_OUTBOX_ENCRYPTION_KEY` was **not** previously set and `active_outbox = 0`, it is safe to generate a fresh 64-hex 256-bit key (e.g., `openssl rand -hex 32`) and set `CIVICFIX_ENCRYPTION_KEY_K1` on Render.
   - If `active_outbox > 0` with unversioned `94718f6` rows, preserve the original key (or drain/inspect pending rows before switching).
3. **Verify `SPRING_FLYWAY_TARGET=34` & `SPRING_FLYWAY_ENABLED=true`** remain intact before triggering the next Render deploy.
