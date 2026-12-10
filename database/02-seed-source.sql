-- In pgAdmin, open Query Tool on participant_source_demo as postgres.
-- This script never deletes or replaces existing data. All records are invented.
BEGIN;
DO $$
BEGIN
    IF current_database() <> 'participant_source_demo' THEN
        RAISE EXCEPTION 'Run this script only in participant_source_demo';
    END IF;
END $$;

CREATE SCHEMA IF NOT EXISTS synthetic_source;

CREATE TABLE IF NOT EXISTS synthetic_source.participants (
    participant_id VARCHAR(64) PRIMARY KEY
);

CREATE TABLE IF NOT EXISTS synthetic_source.dataset_snapshots (
    snapshot_id VARCHAR(64) PRIMARY KEY,
    measurement_code VARCHAR(64) NOT NULL,
    expected_participant_count INTEGER NOT NULL CHECK (expected_participant_count > 0),
    synthetic BOOLEAN NOT NULL
);

CREATE TABLE IF NOT EXISTS synthetic_source.participant_measurements (
    snapshot_id VARCHAR(64) NOT NULL REFERENCES synthetic_source.dataset_snapshots(snapshot_id),
    participant_id VARCHAR(64) NOT NULL REFERENCES synthetic_source.participants(participant_id),
    measurement_value DOUBLE PRECISION NOT NULL CHECK (measurement_value BETWEEN 0 AND 100),
    PRIMARY KEY (snapshot_id, participant_id)
);

INSERT INTO synthetic_source.dataset_snapshots
    (snapshot_id, measurement_code, expected_participant_count, synthetic)
VALUES ('dummy-v1', 'simulated-score', 500, TRUE)
ON CONFLICT DO NOTHING;

INSERT INTO synthetic_source.participants (participant_id)
SELECT 'demo-' || lpad(n::text, 3, '0') FROM generate_series(1, 500) AS n
ON CONFLICT DO NOTHING;

-- Deterministic invented scores; demo-003 is the participant displayed by the UI.
INSERT INTO synthetic_source.participant_measurements
    (snapshot_id, participant_id, measurement_value)
SELECT 'dummy-v1', 'demo-' || lpad(n::text, 3, '0'),
       CASE WHEN n = 3 THEN 65 ELSE 30 + ((n * 17) % 61) END
FROM generate_series(1, 500) AS n
ON CONFLICT DO NOTHING;

-- Reuse the existing login. It owns the app DB but only reads this source schema.
GRANT CONNECT ON DATABASE participant_source_demo TO participant_app;
GRANT USAGE ON SCHEMA synthetic_source TO participant_app;
GRANT SELECT ON ALL TABLES IN SCHEMA synthetic_source TO participant_app;
COMMIT;

SELECT count(*) AS participant_count, avg(measurement_value) AS actual_demo_mean
FROM synthetic_source.participant_measurements WHERE snapshot_id = 'dummy-v1';
