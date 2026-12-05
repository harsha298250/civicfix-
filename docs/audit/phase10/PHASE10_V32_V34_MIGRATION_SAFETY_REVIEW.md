  # CIVICFIX PHASE 10 — V32–V34 PRODUCTION MIGRATION SAFETY REVIEW

  **Date:** 2026-12-01  
  **Workspace:** `C:\Users\harsh\Downloads\stitch_civicfix_ai_platform_design`  
  **Target Code Revision:** `be0c51c6c782e36909c7fc82f4988617208a024d` (`main`)  
  **Target Database (Reported):** Neon `civicfix-production` / branch `production` / database `neondb` (reported latest Flyway version: `V31`; reported snapshot: `2026-12-01`)  
  **Inspection Mode:** Strict read-only source, configuration, SQL, and CI-evidence audit (`0` migrations executed, `0` remote DB/Render changes)  

  ---

  ## 1. Executive Summary & Final Verdict

  **Verdict:** **`CONDITIONALLY SAFE — OPERATOR ACTION REQUIRED`**

  Based on full SQL inspection of `V1`–`V36`, JPA entity validation analysis against `be0c51c`, and Flyway `10.10.0` verification:
  - **`V32` (`LOW` risk)** and **`V33` (`LOW` risk)** are idempotent, transactional, additive-only migrations required for Hibernate `ddl-auto: validate` on `be0c51c`.
  - **`V34` (`MEDIUM` risk)** is transactional and idempotent, enables `postgis`, adds `complaints.geom`, installs a coordinate-validation trigger, backfills valid existing coordinates, and builds a non-`CONCURRENTLY` `GIST` index (`SHARE` lock during backfill/index build).
  - **`SPRING_FLYWAY_TARGET=34`** (supported by `org.flywaydb:flyway-core:10.10.0` and `FlywayProperties.setTarget(String)`) cleanly applies `V32 -> V33 -> V34` while excluding `V35` and `V36`, and `be0c51c` starts cleanly with Hibernate `ddl-auto: validate` at `V34`.

  **Why Conditional (Explicit Blockers):** No read-only connection to `neondb` (`civicfix-production`) is available from this workspace, so the live `flyway_schema_history`, `postgis` extension privilege, `complaints` row count (lock duration), and Neon snapshot/PITR status could not be independently verified here.

  ---

  ## 2. Exact Migration Filenames

  - `V32`: [V32__create_webhook_events_and_suppression_tables.sql](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/backend/src/main/resources/db/migration/V32__create_webhook_events_and_suppression_tables.sql)
  - `V33`: [V33__add_citizen_feedback_and_reopening_metadata.sql](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/backend/src/main/resources/db/migration/V33__add_citizen_feedback_and_reopening_metadata.sql)
  - `V34`: [V34__enable_postgis_and_add_spatial_geometry.sql](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/backend/src/main/resources/db/migration/V34__enable_postgis_and_add_spatial_geometry.sql)
  - *(Excluded/Deferred)* `V35`: [V35__create_ai_daily_quota_table.sql](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/backend/src/main/resources/db/migration/V35__create_ai_daily_quota_table.sql)
  - *(Excluded/Deferred)* `V36`: [V36__add_sla_partial_and_audit_composite_indexes.sql](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/backend/src/main/resources/db/migration/V36__add_sla_partial_and_audit_composite_indexes.sql)

  ---

  ## 3. Detailed Migration-by-Migration Analysis

  ### V32 — Webhook Events, Suppression & Outbox Submission Timestamp (`Risk: LOW`)
  1. **Purpose:** Persist inbound Resend/Svix webhook deduplication records, email recipient suppression list, and outbox submission timestamps for idempotency window separation.
  2. **Tables Created/Modified:** Creates `resend_webhook_events` and `suppressed_recipients` (`IF NOT EXISTS`); alters `email_outbox`.
  3. **Columns Added/Altered:** Adds `email_outbox.submitted_at` (`TIMESTAMP WITH TIME ZONE`, nullable, no default). `resend_webhook_events` defines `id UUID PK DEFAULT gen_random_uuid()`, `svix_id VARCHAR(128) NOT NULL`, `event_type VARCHAR(64) NOT NULL`, `provider_message_id VARCHAR(128)`, `outbox_id UUID`, `payload_json TEXT`, `status VARCHAR(32) NOT NULL`, `received_at TIMESTAMPTZ NOT NULL DEFAULT NOW()`. `suppressed_recipients` defines `id UUID PK DEFAULT gen_random_uuid()`, `email_normalized VARCHAR(255) NOT NULL`, `reason VARCHAR(64) NOT NULL`, `source_outbox_id UUID`, `provider_message_id VARCHAR(128)`, `suppressed_at TIMESTAMPTZ NOT NULL DEFAULT NOW()`.
  4. **Indexes & Constraints:** `uk_resend_webhook_events_svix_id` (`UNIQUE (svix_id)`), `idx_resend_webhook_events_provider_message_id`, `idx_resend_webhook_events_outbox_id`, `idx_resend_webhook_events_received_at`, `uk_suppressed_recipients_email` (`UNIQUE (email_normalized)`), `idx_suppressed_recipients_email`, and partial index `idx_email_outbox_submitted_at WHERE submitted_at IS NOT NULL`.
  5. **Dependencies:** Requires `email_outbox` (`V21`) and `gen_random_uuid()` (`V1` `pgcrypto` / PostgreSQL core).
  6. **Triggers/Functions/Extensions:** None.
  7. **Existing Data Affected:** None (`submitted_at` defaults to `NULL`).
  8. **Transactional & Retry Safety:** Fully transactional (`BEGIN`/`COMMIT` in Flyway); all DDL uses `IF NOT EXISTS`. Safe to retry cleanly if rolled back.
  9. **Locking & Downtime:** Brief metadata-only `ACCESS EXCLUSIVE` lock on `email_outbox` (`ADD COLUMN` nullable without table rewrite) + `SHARE` lock for empty partial index creation (`WHERE submitted_at IS NOT NULL`).
  10. **Rollback Limitations:** Forward-only in Flyway; rollback requires Neon snapshot/PITR restore or manual `DROP TABLE` / `DROP COLUMN` (not recommended via Flyway history edits).

  ### V33 — Citizen Feedback & Reopening Metadata (`Risk: LOW`)
  1. **Purpose:** Persist citizen-requested priority, post-closure satisfaction ratings/comments, and complaint reopening audit metadata.
  2. **Tables Modified:** `complaints`.
  3. **Columns Added:** 7 nullable columns (`ADD COLUMN IF NOT EXISTS`): `citizen_requested_priority VARCHAR(20)`, `satisfaction_rating INTEGER`, `feedback_comments TEXT`, `feedback_submitted_at TIMESTAMPTZ`, `last_reopened_at TIMESTAMPTZ`, `last_reopened_reason TEXT`, `last_reopened_by_user_id UUID REFERENCES users(id) ON DELETE SET NULL`.
  4. **Indexes & Constraints:** `chk_complaints_satisfaction_rating` (`CHECK (satisfaction_rating IS NULL OR (satisfaction_rating >= 1 AND satisfaction_rating <= 5))`) guarded via `pg_constraint` check; partial indexes `idx_complaints_satisfaction_rating` (`WHERE satisfaction_rating IS NOT NULL`) and `idx_complaints_last_reopened_at` (`WHERE last_reopened_at IS NOT NULL`).
  5. **Dependencies:** Requires `complaints` and `users(id)` (`V1`).
  6. **Triggers/Functions/Extensions:** None (uses a `DO $$` block to guard constraint creation).
  7. **Existing Data Affected:** None (`NULL` populated for all 7 columns; existing rows pass `chk_complaints_satisfaction_rating` because `NULL` is allowed).
  8. **Transactional & Retry Safety:** Transactional and idempotent (`IF NOT EXISTS` + `pg_constraint` guard).
  9. **Locking & Downtime:** Brief `ACCESS EXCLUSIVE` metadata lock on `complaints`; `CHECK` constraint validates quickly (all values `NULL`); partial indexes cover zero existing rows.
  10. **Rollback Limitations:** Forward-only in Flyway; restore via Neon snapshot/PITR if needed.

  ### V34 — Enable PostGIS & Add Spatial Geometry (`Risk: MEDIUM`)
  1. **Purpose:** Enable PostGIS, store `SRID 4326` `Point` geometry on `complaints`, enforce coordinate-pair and WGS 84 bounds at the database layer, backfill existing valid rows, and create a `GIST` spatial index.
  2. **Tables Modified:** `complaints`.
  3. **Columns Added:** `geom GEOMETRY(Point, 4326)` (nullable, `ADD COLUMN IF NOT EXISTS`).
  4. **Indexes & Constraints:** `idx_complaints_geom_gist` (`ON complaints USING GIST (geom)`, non-`CONCURRENTLY`).
  5. **Dependencies:** Requires `complaints(latitude, longitude)` (`V1`, `NUMERIC(10,7)`) and PostgreSQL `postgis` extension availability/privileges for the migration role.
  6. **Triggers, Functions & Extensions:** `CREATE EXTENSION IF NOT EXISTS postgis;`, `sync_complaint_geom()` PL/pgSQL function, and `trg_sync_complaint_geom` (`BEFORE INSERT OR UPDATE OF latitude, longitude ON complaints`). Rejects one-sided `NULL` pairs (`22023`) and out-of-range coordinates (`22003`: `lat` outside `[-90,90]`, `lng` outside `[-180,180]`). Unrelated column updates do not fire the trigger.
  7. **Existing Data Affected:** Backfill `UPDATE complaints SET geom = ST_SetSRID(ST_MakePoint(longitude, latitude), 4326)` runs only where `latitude` & `longitude` are both non-null, `geom IS NULL`, and within `[-90,90]` / `[-180,180]`. Any pre-existing out-of-range row is skipped cleanly during backfill (`geom` stays `NULL`), though a subsequent `UPDATE` to its `latitude`/`longitude` will trigger validation.
  8. **Transactional & Retry Safety:** Transactional in Flyway and idempotent (`IF NOT EXISTS`, `CREATE OR REPLACE FUNCTION`, `DROP TRIGGER IF EXISTS`, `WHERE geom IS NULL`).
  9. **Locking & Downtime:** Backfill `UPDATE` acquires row locks on matching `complaints` rows, and `CREATE INDEX idx_complaints_geom_gist` (non-`CONCURRENTLY`) acquires a `SHARE` lock blocking concurrent `INSERT`/`UPDATE`/`DELETE` on `complaints` for the duration of index creation.
  10. **Rollback Limitations:** Disabling/dropping `postgis` extension can cascade if objects depend on it; rollback should use Neon snapshot/PITR.

  ---

  ## 4. Dependency Matrix

  | Migration | Depends On | Required By `V35` / `V36`? | Required By `be0c51c`? | Safe Without `V35`/`V36`? |
  |---|---|---|---|---|
  | **V32** | `V1` (`pgcrypto`), `V21` (`email_outbox`) | No | **YES** (Hibernate `ddl-auto: validate`) | **YES** |
  | **V33** | `V1` (`complaints`, `users`) | No | **YES** (Hibernate `ddl-auto: validate`) | **YES** |
  | **V34** | `V1` (`complaints`), `postgis` extension | No | Optional for Hibernate; enforces DB GIS | **YES** |
  | **V35** | None | N/A | **NO** (`JdbcTemplate` + in-memory fallback) | Excluded (`ABOVE_TARGET`) |
  | **V36** | `V1` (`complaints`, `audit_logs`) | **No dependency on `V35`** | **NO** (indexes only) | Excluded (`ABOVE_TARGET`) |

  ---

  ## 5. Application Compatibility Matrix (`be0c51c`)

  - **Configuration Checked:** [application.yml](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/backend/src/main/resources/application.yml#L37-L49), [application-prod.yml](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/backend/src/main/resources/application-prod.yml), [pom.xml](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/backend/pom.xml) (`flyway-core:10.10.0`, `flyway-database-postgresql:10.10.0`, Spring Boot `3.3.4`).
  - **Entities Requiring `V32`:** [ResendWebhookEvent.java](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/backend/src/main/java/com/civicfix/mail/ResendWebhookEvent.java), [SuppressedRecipient.java](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/backend/src/main/java/com/civicfix/mail/SuppressedRecipient.java), [EmailOutbox.java](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/backend/src/main/java/com/civicfix/mail/EmailOutbox.java#L67) (`submitted_at`).
  - **Entities Requiring `V33`:** [Complaint.java](file:///C:/Users/harsh/Downloads/stitch_civicfix_ai_platform_design/backend/src/main/java/com/civicfix/complaint/Complaint.java#L63-L182) (`citizen_requested_priority`, `satisfaction_rating`, `feedback_comments`, `feedback_submitted_at`, `last_reopened_at`, `last_reopened_reason`, `last_reopened_by_user_id`).
  - **Entities Requiring `V34` / `V35` / `V36`:** None (`Complaint.java` does not map `geom`; `AiQuotaReservationService` handles missing `ai_daily_quota` via `try/catch` in-memory `AtomicInteger` fallback; `V36` is indexes only).
  - **Startup Verdict at `V34`:** `be0c51c` **starts cleanly** with `spring.jpa.hibernate.ddl-auto=validate`, `spring.flyway.enabled=true`, and `SPRING_FLYWAY_TARGET=34`.
  - **Disabling Flyway (`spring.flyway.enabled=false`) Before `V32`–`V33`:** **Will FAIL startup** at Hibernate schema validation (`missing table [resend_webhook_events]` / missing columns on `email_outbox` and `complaints`).

  ---

  ## 6. Production Schema Compatibility Findings (`civicfix-production` / `neondb`)

  - **Confirmed From Workspace Only:** None of `V32`–`V34` objects exist in `V1`–`V31` SQL files (`V1`–`V31` verified locally).
  - **Unverified in Live `neondb` (No Read-Only DB Access Available):**
    1. Actual `flyway_schema_history` rows (must confirm `V31` is latest and `success = true` with no failed/pending rows).
    2. Whether `postgis` extension is already installed or the Render DB role holds `CREATE EXTENSION` privilege in `neondb`.
    3. Exact row count of `complaints` (to bound `V34` backfill + `GIST` index `SHARE` lock duration).
    4. Whether any partial `V32`–`V34` columns/tables were ever manually created outside Flyway.

  ---

  ## 7. Data, Locking & Backup Risk Summary

  - **Data Loss Risk:** `LOW` (`V32`–`V34` add tables/nullable columns and populate new `geom` column only; no `DROP` or destructive updates).
  - **Locking Risk:** `LOW` (`V32`, `V33`) to `MEDIUM` (`V34` `UPDATE complaints` + non-`CONCURRENTLY` `GIST` index `SHARE` lock — schedule in a low-traffic window).
  - **Neon Snapshot / PITR Assessment:** The reported 2026-12-01 Neon production snapshot is appropriate as a baseline, provided the operator verifies **immediately before** execution that the snapshot/PITR restore target is `civicfix-production` (`neondb`) and has zero uncaptured post-snapshot writes they cannot replay.

  ---

  ## 8. Rollback and Recovery Plan

  1. **Primary Recovery:** Restore `civicfix-production` (`neondb`) from the verified 2026-12-01 Neon snapshot branch or PITR timestamp prior to migration start; keep Render `civicfix-backend` on `94718f6`.
  2. **Prohibited Actions:** Never manually delete or edit `flyway_schema_history` rows to fake success; never disable Hibernate `ddl-auto: validate`.

  ---

  ## 9. Test Evidence & Gaps

  - **Source & Config Inspection:** Complete across `V1`–`V36`, JPA entities, `pom.xml`, `application.yml`, and `application-prod.yml`.
  - **Unit & Non-DB Tests (Executed Locally):** `69` non-Mockito classes (`421 / 421` passed), `GisBoundaryValidationTest` (`18 / 18` passed — boundary math only, no PostGIS SQL).
  - **CI Integration Run ([Run 46676333746](https://github.com/harsha298250/civicfix-/actions/runs/46676333746) on `be0c51c`):** `926 / 926` passed (`1` skipped `NeonS3StorageLiveIntegrationTest`) against `postgis/postgis:16-3.4-alpine`, proving `V1`–`V36` + Hibernate `ddl-auto: validate` succeed on a fresh PostGIS 16 database.
  - **Identified Gaps / Untested Assumptions:**
    - CI executed `V1`–`V36`, **not** `SPRING_FLYWAY_TARGET=34` specifically.
    - Zero automated tests assert `trg_sync_complaint_geom` error codes (`22023`/`22003`) or `idx_complaints_geom_gist` `EXPLAIN ANALYZE`.
    - Live `neondb` schema/privileges/row counts remain uninspected here.

  ---

  ## 10. V35 & V36 Exclusion Confirmation

  - **`V35` (`ai_daily_quota`):** Remains **DEFERRED / UNAPPLIED**. `AiQuotaReservationService` falls back safely to in-memory `AtomicInteger`.
  - **`V36` (SLA & audit indexes):** Remains **UNAPPLIED / DEFERRED** for this deployment (`V32`–`V34` have zero dependency on `V36`, and `V36` has zero dependency on `V35`).
  - Setting `SPRING_FLYWAY_TARGET=34` executes **`V32 -> V33 -> V34` independently** without `V35` or `V36`.

  ---

  ## 11. Final Recommendation & Blockers

  - **Verdict:** **`CONDITIONALLY SAFE — OPERATOR ACTION REQUIRED`**
  - **Read-Only Pre-Flight Checks Required in `neondb` Before Owner Approval:**
    ```sql
    SELECT installed_rank, version, description, success FROM flyway_schema_history ORDER BY installed_rank DESC LIMIT 10;
    SELECT extname, extversion FROM pg_extension WHERE extname IN ('pgcrypto', 'postgis');
    SELECT COUNT(*) AS complaint_count FROM complaints;
    ```
  - **Recommended Next Step:** Run those three read-only queries in `civicfix-production` (`neondb`), confirm the 2026-12-01 Neon snapshot/PITR is current, and then authorize `SPRING_FLYWAY_TARGET=34` (`V32`–`V34` only) alongside `be0c51c` Render deployment.
