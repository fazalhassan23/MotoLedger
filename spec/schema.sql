-- Personal Vehicle Ledger reference SQLite schema v1 (original, not Fuelio's schema).
-- Executable design reference. Implement matching Room entities and migration tests.
-- Decimal strings are canonical, validated by domain; never SUM monetary TEXT as FLOAT.
PRAGMA foreign_keys=ON;
BEGIN;
CREATE TABLE vehicle (
 id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL CHECK(length(trim(name))>0), kind TEXT NOT NULL,
 make TEXT, model TEXT, model_year INTEGER, vin TEXT, plate TEXT, insurance_ref TEXT, description TEXT,
 currency TEXT NOT NULL CHECK(length(currency)=3), distance_unit TEXT NOT NULL CHECK(distance_unit IN ('KM','MI')),
 timezone TEXT NOT NULL, archived INTEGER NOT NULL DEFAULT 0 CHECK(archived IN (0,1)), sort_order INTEGER NOT NULL DEFAULT 0,
 acquired_date TEXT, created_ms INTEGER NOT NULL, updated_ms INTEGER NOT NULL
);
CREATE TABLE tank (
 id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE,
 slot INTEGER NOT NULL CHECK(slot>0), name TEXT NOT NULL, fuel_family TEXT NOT NULL, dimension TEXT NOT NULL CHECK(dimension IN ('VOLUME','MASS','GAS_VOLUME','ENERGY')),
 canonical_unit TEXT NOT NULL CHECK(canonical_unit IN ('L','KG','M3','KWH')), display_unit TEXT NOT NULL, economy_unit TEXT NOT NULL,
 capacity_decimal TEXT, reserve_decimal TEXT, active INTEGER NOT NULL DEFAULT 1 CHECK(active IN (0,1)),
 UNIQUE(vehicle_id,slot), UNIQUE(vehicle_id,id)
);
CREATE TABLE odo_segment (
 id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE,
 start_ms INTEGER, raw_start_m INTEGER NOT NULL CHECK(raw_start_m>=0), offset_m INTEGER NOT NULL,
 reason TEXT NOT NULL, created_ms INTEGER NOT NULL, UNIQUE(vehicle_id,id)
);
CREATE TABLE odo_observation (
 id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE, segment_id TEXT NOT NULL,
 event_ms INTEGER, local_datetime TEXT NOT NULL, zone TEXT NOT NULL, time_precision TEXT NOT NULL CHECK(time_precision IN ('DATE','MINUTE','SECOND','MILLISECOND')),
 source_ordinal INTEGER NOT NULL DEFAULT 0, raw_decimal TEXT NOT NULL, raw_unit TEXT NOT NULL,
 raw_m INTEGER NOT NULL CHECK(raw_m>=0), logical_m INTEGER NOT NULL CHECK(logical_m>=0),
 origin TEXT NOT NULL CHECK(origin IN ('FUEL','COST','MANUAL','TRIP','IMPORT')), valid INTEGER NOT NULL DEFAULT 1 CHECK(valid IN (0,1)), note TEXT,
 FOREIGN KEY(vehicle_id,segment_id) REFERENCES odo_segment(vehicle_id,id), UNIQUE(vehicle_id,id)
);
CREATE INDEX odo_vehicle_time ON odo_observation(vehicle_id,local_datetime,source_ordinal);
CREATE TABLE station (
 id TEXT PRIMARY KEY NOT NULL, provider TEXT NOT NULL DEFAULT 'LOCAL', provider_station_id TEXT, name TEXT NOT NULL,
 brand TEXT, address TEXT, country_code TEXT, latitude REAL, longitude REAL, services_json TEXT, note TEXT,
 personal_like INTEGER NOT NULL DEFAULT 0 CHECK(personal_like IN (0,1)), provider_likes INTEGER, provider_visits INTEGER, observed_ms INTEGER,
 CHECK((latitude IS NULL AND longitude IS NULL) OR (latitude IS NOT NULL AND longitude IS NOT NULL AND latitude BETWEEN -90 AND 90 AND longitude BETWEEN -180 AND 180)),
 UNIQUE(provider,provider_station_id)
);
CREATE TABLE favorite_station (
 id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE, station_id TEXT NOT NULL REFERENCES station(id) ON DELETE CASCADE,
 created_ms INTEGER NOT NULL, UNIQUE(vehicle_id,station_id)
);
CREATE TABLE station_price (
 id TEXT PRIMARY KEY NOT NULL, station_id TEXT NOT NULL REFERENCES station(id) ON DELETE CASCADE,
 fuel_type TEXT NOT NULL, dimension TEXT NOT NULL, unit TEXT NOT NULL, price_decimal TEXT NOT NULL, currency TEXT NOT NULL,
 observed_ms INTEGER NOT NULL, source TEXT NOT NULL, quality TEXT NOT NULL, source_ref TEXT, recorded_ms INTEGER NOT NULL
);
CREATE INDEX station_price_latest ON station_price(station_id,fuel_type,currency,unit,observed_ms DESC);
CREATE TABLE weather_observation (
 id TEXT PRIMARY KEY NOT NULL, observed_ms INTEGER, temperature_c_decimal TEXT, condition TEXT, humidity_decimal TEXT, source TEXT NOT NULL,
 status TEXT NOT NULL, raw_json TEXT
);
CREATE TABLE fuel_entry (
 id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE,
 tank_id TEXT NOT NULL, odo_id TEXT NOT NULL UNIQUE, event_ms INTEGER, local_datetime TEXT NOT NULL, zone TEXT NOT NULL,
 time_precision TEXT NOT NULL, source_ordinal INTEGER NOT NULL DEFAULT 0,
 fuel_type TEXT NOT NULL, quantity_decimal TEXT NOT NULL, quantity_unit TEXT NOT NULL, original_quantity TEXT NOT NULL, original_unit TEXT NOT NULL,
 unit_price_decimal TEXT, paid_decimal TEXT, gross_decimal TEXT, discount_decimal TEXT, discount_kind TEXT, discount_input_decimal TEXT,
 currency TEXT NOT NULL, price_quality TEXT NOT NULL DEFAULT 'UNKNOWN', fill_kind TEXT NOT NULL CHECK(fill_kind IN ('FULL','PARTIAL','VIRTUAL','UNKNOWN')),
 missed_previous INTEGER NOT NULL DEFAULT 0 CHECK(missed_previous IN (0,1)), excluded_distance_m INTEGER NOT NULL DEFAULT 0 CHECK(excluded_distance_m>=0),
 before_level_decimal TEXT, after_level_decimal TEXT, capacity_at_event_decimal TEXT, level_quality TEXT, station_id TEXT REFERENCES station(id) ON DELETE SET NULL,
 station_label TEXT, city TEXT, latitude REAL, longitude REAL, weather_id TEXT REFERENCES weather_observation(id) ON DELETE SET NULL, notes TEXT,
 created_ms INTEGER NOT NULL, updated_ms INTEGER NOT NULL,
 CHECK((latitude IS NULL AND longitude IS NULL) OR (latitude IS NOT NULL AND longitude IS NOT NULL AND latitude BETWEEN -90 AND 90 AND longitude BETWEEN -180 AND 180)),
 FOREIGN KEY(vehicle_id,tank_id) REFERENCES tank(vehicle_id,id), FOREIGN KEY(vehicle_id,odo_id) REFERENCES odo_observation(vehicle_id,id), UNIQUE(vehicle_id,id)
);
CREATE INDEX fuel_vehicle_time ON fuel_entry(vehicle_id,local_datetime,source_ordinal);
CREATE INDEX fuel_tank_time ON fuel_entry(tank_id,local_datetime,source_ordinal);
CREATE TABLE consumption_segment (
 id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE, tank_id TEXT NOT NULL,
 start_fuel_id TEXT NOT NULL REFERENCES fuel_entry(id) ON DELETE CASCADE, end_fuel_id TEXT NOT NULL REFERENCES fuel_entry(id) ON DELETE CASCADE,
 distance_m INTEGER NOT NULL, consumed_decimal TEXT, canonical_unit TEXT NOT NULL, cost_estimate_decimal TEXT, currency TEXT, quality TEXT NOT NULL,
 reason TEXT, price_model TEXT, algorithm_version INTEGER NOT NULL, generated_ms INTEGER NOT NULL,
 FOREIGN KEY(vehicle_id,tank_id) REFERENCES tank(vehicle_id,id), UNIQUE(tank_id,start_fuel_id,end_fuel_id)
);
CREATE TABLE cost_category (
 id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, color TEXT, icon TEXT, sort_order INTEGER NOT NULL DEFAULT 0,
 archived INTEGER NOT NULL DEFAULT 0 CHECK(archived IN (0,1)), created_ms INTEGER NOT NULL
);
CREATE TABLE cost_template (
 id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE, category_id TEXT NOT NULL REFERENCES cost_category(id),
 title TEXT NOT NULL, amount_decimal TEXT, currency TEXT NOT NULL, direction TEXT NOT NULL CHECK(direction IN ('EXPENSE','INCOME')),
 anchor_date TEXT NOT NULL, interval_months INTEGER, interval_days INTEGER, next_date TEXT, auto_post INTEGER NOT NULL DEFAULT 0 CHECK(auto_post IN (0,1)),
 status TEXT NOT NULL, notes TEXT, created_ms INTEGER NOT NULL, updated_ms INTEGER NOT NULL, UNIQUE(vehicle_id,id)
);
CREATE TABLE cost_entry (
 id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE,
 category_id TEXT NOT NULL REFERENCES cost_category(id), odo_id TEXT UNIQUE, title TEXT NOT NULL, event_ms INTEGER, local_datetime TEXT NOT NULL,
 zone TEXT NOT NULL, time_precision TEXT NOT NULL, source_ordinal INTEGER NOT NULL DEFAULT 0,
 amount_decimal TEXT, currency TEXT NOT NULL, direction TEXT NOT NULL CHECK(direction IN ('EXPENSE','INCOME')), status TEXT NOT NULL CHECK(status IN ('ACTUAL','DRAFT','VOID','UNRESOLVED')),
 vendor TEXT, place TEXT, notes TEXT, template_id TEXT REFERENCES cost_template(id) ON DELETE SET NULL, occurrence_date TEXT,
 created_ms INTEGER NOT NULL, updated_ms INTEGER NOT NULL,
 FOREIGN KEY(vehicle_id,odo_id) REFERENCES odo_observation(vehicle_id,id), UNIQUE(vehicle_id,id), UNIQUE(template_id,occurrence_date)
);
CREATE INDEX cost_vehicle_time ON cost_entry(vehicle_id,local_datetime);
CREATE INDEX cost_category_time ON cost_entry(category_id,local_datetime);
CREATE TABLE reminder (
 id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE,
 category_id TEXT REFERENCES cost_category(id), source_cost_id TEXT REFERENCES cost_entry(id) ON DELETE SET NULL, title TEXT NOT NULL, note TEXT,
 anchor_date TEXT, anchor_odo_m INTEGER, due_date TEXT, due_odo_m INTEGER, warning_days INTEGER NOT NULL DEFAULT 7 CHECK(warning_days>=0),
 warning_distance_m INTEGER NOT NULL DEFAULT 500000 CHECK(warning_distance_m>=0), repeat_months INTEGER, repeat_distance_m INTEGER,
 status TEXT NOT NULL CHECK(status IN ('ACTIVE','PAUSED','COMPLETED','ARCHIVED','UNRESOLVED')), snooze_until_ms INTEGER,
 occurrence INTEGER NOT NULL DEFAULT 0, created_ms INTEGER NOT NULL, updated_ms INTEGER NOT NULL,
 CHECK(due_date IS NOT NULL OR due_odo_m IS NOT NULL OR status='UNRESOLVED')
);
CREATE INDEX reminders_vehicle_status ON reminder(vehicle_id,status,due_date,due_odo_m);
CREATE TABLE reminder_completion (
 id TEXT PRIMARY KEY NOT NULL, reminder_id TEXT NOT NULL REFERENCES reminder(id) ON DELETE CASCADE, occurrence INTEGER NOT NULL,
 completed_date TEXT NOT NULL, completed_odo_m INTEGER, previous_due_date TEXT, previous_due_odo_m INTEGER, next_due_date TEXT, next_due_odo_m INTEGER,
 linked_cost_id TEXT REFERENCES cost_entry(id) ON DELETE SET NULL, notes TEXT, created_ms INTEGER NOT NULL, UNIQUE(reminder_id,occurrence)
);
CREATE TABLE trip_category (
 id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, color TEXT, archived INTEGER NOT NULL DEFAULT 0 CHECK(archived IN (0,1))
);
CREATE TABLE work_schedule (
 id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT REFERENCES vehicle(id) ON DELETE CASCADE, category_id TEXT NOT NULL REFERENCES trip_category(id),
 day_mask INTEGER NOT NULL, start_minute INTEGER NOT NULL CHECK(start_minute BETWEEN 0 AND 1439), end_minute INTEGER NOT NULL CHECK(end_minute BETWEEN 0 AND 1439),
 zone TEXT NOT NULL, active INTEGER NOT NULL DEFAULT 1 CHECK(active IN (0,1))
);
CREATE TABLE trip (
 id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE, category_id TEXT REFERENCES trip_category(id),
 source TEXT NOT NULL CHECK(source IN ('MANUAL','GPS','IMPORT')), status TEXT NOT NULL CHECK(status IN ('REVIEW','SAVED','UNRESOLVED')),
 start_ms INTEGER, end_ms INTEGER, start_local TEXT NOT NULL, end_local TEXT, zone TEXT NOT NULL, distance_m INTEGER CHECK(distance_m>=0),
 active_duration_ms INTEGER CHECK(active_duration_ms>=0), moving_duration_ms INTEGER CHECK(moving_duration_ms>=0), max_speed_mps REAL,
 start_label TEXT, end_label TEXT, notes TEXT, classification_source TEXT NOT NULL DEFAULT 'MANUAL',
 rate_decimal TEXT, rate_unit TEXT, rate_method TEXT, estimate_decimal TEXT, currency TEXT, odo_id TEXT UNIQUE,
 source_route_quality TEXT, created_ms INTEGER NOT NULL, updated_ms INTEGER NOT NULL,
 FOREIGN KEY(vehicle_id,odo_id) REFERENCES odo_observation(vehicle_id,id), UNIQUE(vehicle_id,id)
);
CREATE INDEX trip_vehicle_time ON trip(vehicle_id,start_local);
CREATE TABLE tracking_session (
 id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE, trip_id TEXT UNIQUE REFERENCES trip(id) ON DELETE CASCADE,
 singleton INTEGER NOT NULL DEFAULT 1 CHECK(singleton=1), status TEXT NOT NULL CHECK(status IN ('STARTING','RECORDING','PAUSED','FINALIZING','RECOVERABLE','ENDED')),
 started_ms INTEGER NOT NULL, last_checkpoint_ms INTEGER, segment_no INTEGER NOT NULL DEFAULT 0, trigger TEXT NOT NULL, state_json TEXT
);
CREATE UNIQUE INDEX only_one_active_session ON tracking_session(singleton) WHERE status IN ('STARTING','RECORDING','PAUSED','FINALIZING','RECOVERABLE');
CREATE TABLE trip_point (
 trip_id TEXT NOT NULL REFERENCES trip(id) ON DELETE CASCADE, seq INTEGER NOT NULL, segment_no INTEGER NOT NULL,
 captured_ms INTEGER NOT NULL, elapsed_nanos INTEGER, latitude REAL NOT NULL CHECK(latitude BETWEEN -90 AND 90), longitude REAL NOT NULL CHECK(longitude BETWEEN -180 AND 180),
 accuracy_m REAL CHECK(accuracy_m>=0), altitude_m REAL, speed_mps REAL CHECK(speed_mps>=0), accepted INTEGER NOT NULL CHECK(accepted IN (0,1)), rejection_reason TEXT,
 PRIMARY KEY(trip_id,seq)
);
CREATE TABLE trip_stop (
 id TEXT PRIMARY KEY NOT NULL, trip_id TEXT NOT NULL REFERENCES trip(id) ON DELETE CASCADE,
 start_ms INTEGER NOT NULL, end_ms INTEGER NOT NULL CHECK(end_ms>=start_ms), latitude REAL, longitude REAL, method TEXT NOT NULL
);
CREATE TABLE bluetooth_binding (
 id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE, association_key TEXT NOT NULL UNIQUE,
 label TEXT, enabled INTEGER NOT NULL CHECK(enabled IN (0,1)), disconnect_policy TEXT NOT NULL CHECK(disconnect_policy IN ('STOP','PAUSE')), grace_seconds INTEGER NOT NULL DEFAULT 120
);
CREATE TABLE media (
 id TEXT PRIMARY KEY NOT NULL, relative_path TEXT NOT NULL UNIQUE, sha256 TEXT NOT NULL, byte_length INTEGER NOT NULL CHECK(byte_length>=0),
 mime_type TEXT NOT NULL, original_filename TEXT, note TEXT, created_ms INTEGER NOT NULL
);
CREATE INDEX media_hash ON media(sha256);
-- One attachment record, one owner, real FK enforcement instead of generic unvalidated polymorphic id.
CREATE TABLE attachment (
 id TEXT PRIMARY KEY NOT NULL, media_id TEXT NOT NULL REFERENCES media(id), vehicle_id TEXT REFERENCES vehicle(id) ON DELETE CASCADE,
 fuel_id TEXT REFERENCES fuel_entry(id) ON DELETE CASCADE, cost_id TEXT REFERENCES cost_entry(id) ON DELETE CASCADE, trip_id TEXT REFERENCES trip(id) ON DELETE CASCADE,
 role TEXT NOT NULL, caption TEXT,
 CHECK((vehicle_id IS NOT NULL)+(fuel_id IS NOT NULL)+(cost_id IS NOT NULL)+(trip_id IS NOT NULL)=1)
);
CREATE INDEX attach_fuel ON attachment(fuel_id);
CREATE INDEX attach_cost ON attachment(cost_id);
CREATE INDEX attach_trip ON attachment(trip_id);
CREATE TABLE route_plan (
 id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE, tank_id TEXT NOT NULL,
 title TEXT, origin_json TEXT NOT NULL, destination_json TEXT NOT NULL, options_json TEXT NOT NULL, provider TEXT, distance_m INTEGER,
 eta_seconds INTEGER, polyline_json TEXT, estimates_json TEXT, source_ms INTEGER, created_ms INTEGER NOT NULL,
 FOREIGN KEY(vehicle_id,tank_id) REFERENCES tank(vehicle_id,id)
);
CREATE TABLE route_stop (
 id TEXT PRIMARY KEY NOT NULL, plan_id TEXT NOT NULL REFERENCES route_plan(id) ON DELETE CASCADE, seq INTEGER NOT NULL,
 station_id TEXT REFERENCES station(id) ON DELETE SET NULL, projected_distance_m INTEGER, assumptions_json TEXT NOT NULL, UNIQUE(plan_id,seq)
);
CREATE TABLE import_session (
 id TEXT PRIMARY KEY NOT NULL, source_name TEXT NOT NULL, source_hash TEXT NOT NULL, adapter_version TEXT NOT NULL,
 status TEXT NOT NULL CHECK(status IN ('STAGED','PREVIEW','COMMITTING','COMMITTED','CANCELLED','FAILED','ROLLED_BACK')),
 archive_media_id TEXT REFERENCES media(id), plan_json TEXT, reconciliation_json TEXT, created_ms INTEGER NOT NULL, finished_ms INTEGER
);
CREATE TABLE import_row (
 id TEXT PRIMARY KEY NOT NULL, session_id TEXT NOT NULL REFERENCES import_session(id) ON DELETE CASCADE,
 member_path TEXT NOT NULL, section TEXT NOT NULL, row_no INTEGER NOT NULL, raw_json TEXT NOT NULL, normalized_json TEXT,
 status TEXT NOT NULL CHECK(status IN ('PENDING','READY','IMPORTED','DUPLICATE','CONFLICT','ARCHIVED','INVALID','SKIPPED_APPROVED')),
 reason TEXT, target_kind TEXT, target_id TEXT, UNIQUE(session_id,member_path,section,row_no)
);
CREATE INDEX import_session_status ON import_row(session_id,status);
-- Generic provenance is intentionally not a hard FK to a business row: it survives user deletion as tombstone.
CREATE TABLE import_identity (
 id TEXT PRIMARY KEY NOT NULL, source_system TEXT NOT NULL, source_namespace TEXT NOT NULL, entity_kind TEXT NOT NULL, source_key TEXT NOT NULL,
 target_id TEXT, source_hash TEXT NOT NULL, source_lastupdated TEXT, session_id TEXT NOT NULL REFERENCES import_session(id), deleted_local INTEGER NOT NULL DEFAULT 0 CHECK(deleted_local IN (0,1)),
 UNIQUE(source_system,source_namespace,entity_kind,source_key)
);
CREATE TABLE import_vehicle_binding (
 id TEXT PRIMARY KEY NOT NULL, source_namespace TEXT NOT NULL, source_vehicle_key TEXT NOT NULL, vehicle_id TEXT REFERENCES vehicle(id) ON DELETE SET NULL,
 evidence_json TEXT NOT NULL, UNIQUE(source_namespace,source_vehicle_key)
);
CREATE TABLE backup_job (
 id TEXT PRIMARY KEY NOT NULL, provider TEXT NOT NULL, status TEXT NOT NULL, snapshot_hash TEXT, destination_ref TEXT, remote_id TEXT, error_code TEXT,
 created_ms INTEGER NOT NULL, finished_ms INTEGER
);
CREATE TABLE recovery_journal (
 id TEXT PRIMARY KEY NOT NULL, operation TEXT NOT NULL, state TEXT NOT NULL, payload_json TEXT NOT NULL, created_ms INTEGER NOT NULL, updated_ms INTEGER NOT NULL
);
CREATE TABLE notification_delivery (
 id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE, local_date TEXT NOT NULL, kind TEXT NOT NULL, state_hash TEXT NOT NULL,
 delivered_ms INTEGER, UNIQUE(vehicle_id,local_date,kind,state_hash)
);
PRAGMA user_version=1;
COMMIT;
