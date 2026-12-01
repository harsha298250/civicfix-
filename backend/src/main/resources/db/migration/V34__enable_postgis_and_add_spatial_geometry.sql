-- Flyway Migration V34: Enable PostGIS and Add Spatial Geometry
-- Phase 4: GIS & Location Intelligence
-- Safe forward-only migration: preserves latitude and longitude columns and all existing B-Tree indexes.
-- Implements database-level trigger synchronization to keep geom updated with SRID 4326.

-- 1. Enable PostGIS Extension if available
CREATE EXTENSION IF NOT EXISTS postgis;

-- 2. Add Geometry Point column (SRID 4326: WGS 84 coordinate system)
ALTER TABLE complaints
    ADD COLUMN IF NOT EXISTS geom GEOMETRY(Point, 4326);

-- 3. Trigger Function: Synchronize coordinate changes to geom
-- Ensures:
--   a) New inserts with valid lat/long populate geom as Point(longitude, latitude) (EPSG:4326, X=lng, Y=lat).
--   b) Latitude-only or longitude-only updates synchronize geom.
--   c) Setting coordinates to NULL (or one coordinate to NULL) sets geom to NULL.
--   d) Invalid non-null coordinates outside WGS 84 range (-90 to 90 lat, -180 to 180 lng) are explicitly rejected via RAISE EXCEPTION, preventing invalid coordinates from remaining silently stored.
--   e) Unrelated updates (status, notes, priority, etc.) do not recompute geom (enforced via OF latitude, longitude on trigger definition).
CREATE OR REPLACE FUNCTION sync_complaint_geom()
RETURNS TRIGGER AS $$
BEGIN
    -- If both coordinates are NULL, set geom to NULL
    IF NEW.latitude IS NULL AND NEW.longitude IS NULL THEN
        NEW.geom := NULL;
        RETURN NEW;
    END IF;

    -- If one coordinate is NULL while the other is non-null, reject as incomplete
    IF (NEW.latitude IS NULL AND NEW.longitude IS NOT NULL) OR 
       (NEW.latitude IS NOT NULL AND NEW.longitude IS NULL) THEN
        RAISE EXCEPTION 'Invalid coordinate pair: latitude and longitude must both be provided or both be NULL (lat: %, lng: %)', 
            NEW.latitude, NEW.longitude
            USING ERRCODE = '22023'; -- invalid_parameter_value
    END IF;

    -- Strict WGS 84 bounds validation: reject invalid coordinates explicitly
    IF NEW.latitude < -90.0 OR NEW.latitude > 90.0 THEN
        RAISE EXCEPTION 'Latitude % is out of valid WGS 84 geographic range [-90.0, 90.0]', NEW.latitude
            USING ERRCODE = '22003'; -- numeric_value_out_of_range
    END IF;

    IF NEW.longitude < -180.0 OR NEW.longitude > 180.0 THEN
        RAISE EXCEPTION 'Longitude % is out of valid WGS 84 geographic range [-180.0, 180.0]', NEW.longitude
            USING ERRCODE = '22003'; -- numeric_value_out_of_range
    END IF;

    -- Populate geometry: Longitude is X, Latitude is Y in ST_MakePoint(X, Y)
    NEW.geom := ST_SetSRID(ST_MakePoint(NEW.longitude, NEW.latitude), 4326);
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_sync_complaint_geom ON complaints;
CREATE TRIGGER trg_sync_complaint_geom
    BEFORE INSERT OR UPDATE OF latitude, longitude ON complaints
    FOR EACH ROW
    EXECUTE FUNCTION sync_complaint_geom();

-- 4. Initial Backfill: Synchronize existing complaint records with valid coordinates
UPDATE complaints
SET geom = ST_SetSRID(ST_MakePoint(longitude, latitude), 4326)
WHERE latitude IS NOT NULL 
  AND longitude IS NOT NULL 
  AND geom IS NULL
  AND latitude >= -90.0 AND latitude <= 90.0
  AND longitude >= -180.0 AND longitude <= 180.0;

-- 5. Spatial Indexing: GIST index on geom column
CREATE INDEX IF NOT EXISTS idx_complaints_geom_gist
    ON complaints USING GIST (geom);
