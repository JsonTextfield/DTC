-- ============================================================================
-- import_gtfs.sql
-- Builds a compact SQLite database from a folder of GTFS static .txt files,
-- keeping only the tables queried by the app (stops, routes, trips,
-- stop_routes). stop_times.txt is imported temporarily to precompute
-- stop_routes and then dropped before VACUUM to minimize OTA download size.
--
-- USAGE (run from the directory that contains the .txt files):
--     sqlite3 gtfs.db < /path/to/import_gtfs.sql
-- or:
--     sqlite3 gtfs.db ".read /path/to/import_gtfs.sql"
--
-- Requires the sqlite3 command-line shell (the .import / .mode commands are
-- shell features, not plain SQL). File paths below are relative to the
-- directory you run the command from.
--
-- Re-runnable: every table is dropped and rebuilt each time.
--
-- Files expected: stops.txt, routes.txt, trips.txt, stop_times.txt.
-- ============================================================================

.bail on

PRAGMA journal_mode = OFF;
PRAGMA synchronous = OFF;
PRAGMA temp_store = MEMORY;

-- Match GtfsDatabase.Schema.version in SQLDelight so drivers open the prebuilt
-- database directly without attempting schema creation/migrations.
PRAGMA user_version = 1;

-- ----------------------------------------------------------------------------
-- 1. Drop everything so the script can be re-run
-- ----------------------------------------------------------------------------
DROP TABLE IF EXISTS stop_routes;
DROP TABLE IF EXISTS shapes;
DROP TABLE IF EXISTS calendar_dates;
DROP TABLE IF EXISTS calendar;
DROP TABLE IF EXISTS stop_times;
DROP TABLE IF EXISTS trips;
DROP TABLE IF EXISTS routes;
DROP TABLE IF EXISTS stops;
DROP TABLE IF EXISTS agency;

DROP TABLE IF EXISTS stg_stops;
DROP TABLE IF EXISTS stg_routes;
DROP TABLE IF EXISTS stg_trips;
DROP TABLE IF EXISTS stg_stop_times;

-- ----------------------------------------------------------------------------
-- 2. Final tables (typed). Indexes are created after loading, which is faster.
-- ----------------------------------------------------------------------------
CREATE TABLE stops (
    stop_id             TEXT PRIMARY KEY,
    stop_code           TEXT,
    stop_name           TEXT,
    stop_lat            REAL,
    stop_lon            REAL,
    location_type       INTEGER,
    parent_station      TEXT,
    wheelchair_boarding INTEGER
);

CREATE TABLE routes (
    route_id         TEXT PRIMARY KEY,
    route_short_name TEXT,
    route_long_name  TEXT,
    route_type       INTEGER,
    route_color      TEXT,
    route_text_color TEXT
);

CREATE TABLE trips (
    trip_id       TEXT PRIMARY KEY,
    route_id      TEXT NOT NULL,
    service_id    TEXT NOT NULL,
    trip_headsign TEXT,
    direction_id  INTEGER,
    block_id      TEXT,
    shape_id      TEXT
);

-- Precomputed: which routes/headsigns serve each stop. Filled in step 5.
CREATE TABLE stop_routes (
    stop_id       TEXT NOT NULL,
    route_id      TEXT NOT NULL,
    direction_id  INTEGER,
    trip_headsign TEXT
);

-- ----------------------------------------------------------------------------
-- 3. Import each .txt file as CSV into a temporary staging table.
--    SQLite creates the staging table from the file's header row (all TEXT),
--    so this works no matter what order the columns appear in.
-- ----------------------------------------------------------------------------
.mode csv

.import stops.txt      stg_stops
.import routes.txt     stg_routes
.import trips.txt      stg_trips
.import stop_times.txt stg_stop_times

-- ----------------------------------------------------------------------------
-- 4. Copy from staging into the typed tables.
--    CSV imports empty fields as '' (not NULL), so NULLIF(x, '') restores NULL.
-- ----------------------------------------------------------------------------
BEGIN;

INSERT INTO stops (stop_id, stop_code, stop_name, stop_lat, stop_lon,
                   location_type, parent_station, wheelchair_boarding)
SELECT stop_id,
       NULLIF(stop_code, ''),
       NULLIF(stop_name, ''),
       CAST(NULLIF(stop_lat, '') AS REAL),
       CAST(NULLIF(stop_lon, '') AS REAL),
       CAST(NULLIF(location_type, '') AS INTEGER),
       NULLIF(parent_station, ''),
       CAST(NULLIF(wheelchair_boarding, '') AS INTEGER)
FROM stg_stops;

INSERT INTO routes (route_id, route_short_name, route_long_name, route_type,
                    route_color, route_text_color)
SELECT route_id,
       NULLIF(route_short_name, ''),
       NULLIF(route_long_name, ''),
       CAST(NULLIF(route_type, '') AS INTEGER),
       NULLIF(route_color, ''),
       NULLIF(route_text_color, '')
FROM stg_routes;

INSERT INTO trips (trip_id, route_id, service_id, trip_headsign,
                   direction_id, block_id, shape_id)
SELECT trip_id,
       route_id,
       service_id,
       NULLIF(trip_headsign, ''),
       CAST(NULLIF(direction_id, '') AS INTEGER),
       NULLIF(block_id, ''),
       NULLIF(shape_id, '')
FROM stg_trips;

COMMIT;

-- ----------------------------------------------------------------------------
-- 5. Precompute stop -> routes lookup directly from stg_stop_times, then index
-- ----------------------------------------------------------------------------
CREATE INDEX idx_stops_name  ON stops(stop_name);
CREATE INDEX idx_trips_route ON trips(route_id);

INSERT INTO stop_routes (stop_id, route_id, direction_id, trip_headsign)
SELECT DISTINCT st.stop_id, t.route_id, t.direction_id, t.trip_headsign
FROM stg_stop_times st
JOIN trips t ON t.trip_id = st.trip_id;

CREATE INDEX idx_stop_routes_stop ON stop_routes(stop_id);

-- ----------------------------------------------------------------------------
-- 6. Clean up staging tables and compact the file
-- ----------------------------------------------------------------------------
DROP TABLE stg_stops;
DROP TABLE stg_routes;
DROP TABLE stg_trips;
DROP TABLE stg_stop_times;

ANALYZE;
VACUUM;

-- ----------------------------------------------------------------------------
-- 7. Sanity check: row counts
-- ----------------------------------------------------------------------------
.mode column
.headers on

SELECT 'stops' AS tbl, COUNT(*) AS rows FROM stops
UNION ALL SELECT 'routes',      COUNT(*) FROM routes
UNION ALL SELECT 'trips',       COUNT(*) FROM trips
UNION ALL SELECT 'stop_routes', COUNT(*) FROM stop_routes;
