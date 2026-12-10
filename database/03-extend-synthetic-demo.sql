-- Run manually in participant_source_demo after 02-seed-source.sql.
-- Adds invented measurements and a changed-score snapshot. Never overwrites existing values.
BEGIN;
DO $$
BEGIN
    IF current_database() <> 'participant_source_demo' THEN
        RAISE EXCEPTION 'Run only in participant_source_demo';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM synthetic_source.dataset_snapshots WHERE snapshot_id='dummy-v1' AND synthetic=TRUE)
       OR EXISTS (SELECT 1 FROM synthetic_source.dataset_snapshots WHERE synthetic=FALSE) THEN
        RAISE EXCEPTION 'Expected the existing synthetic-only demo source';
    END IF;
    IF EXISTS (SELECT 1 FROM synthetic_source.dataset_snapshots WHERE snapshot_id='dummy-wellbeing-v1'
        AND (measurement_code<>'simulated-wellbeing' OR expected_participant_count<>500 OR NOT synthetic))
       OR EXISTS (SELECT 1 FROM synthetic_source.dataset_snapshots WHERE snapshot_id='dummy-v2'
        AND (measurement_code<>'simulated-score' OR expected_participant_count<>500 OR NOT synthetic)) THEN
        RAISE EXCEPTION 'Conflicting demo snapshot metadata; nothing was changed';
    END IF;
END $$;
INSERT INTO synthetic_source.participants(participant_id)
SELECT 'demo-' || lpad(n::text,3,'0') FROM generate_series(1,500) n ON CONFLICT DO NOTHING;
INSERT INTO synthetic_source.dataset_snapshots(snapshot_id,measurement_code,expected_participant_count,synthetic)
VALUES ('dummy-wellbeing-v1','simulated-wellbeing',500,TRUE),('dummy-v2','simulated-score',500,TRUE)
ON CONFLICT DO NOTHING;
INSERT INTO synthetic_source.participant_measurements(snapshot_id,participant_id,measurement_value)
SELECT 'dummy-wellbeing-v1','demo-' || lpad(n::text,3,'0'),(n*29)%101 FROM generate_series(1,500) n
ON CONFLICT DO NOTHING;
INSERT INTO synthetic_source.participant_measurements(snapshot_id,participant_id,measurement_value)
SELECT 'dummy-v2','demo-' || lpad(n::text,3,'0'),(n*17)%101 FROM generate_series(1,500) n
ON CONFLICT DO NOTHING;
COMMIT;
