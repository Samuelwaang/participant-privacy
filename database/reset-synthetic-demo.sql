-- DUMMY DATA ONLY. Stop the backend before running this script.
-- In a separate Query Tool statement, explicitly confirm:
-- SET participant_privacy.confirm_synthetic_reset = 'yes';
-- This erases application release history, spending, reviews, settings and snapshot selections.
-- Accounts, schema migrations, and the separate source database are preserved.
-- Never use this to replenish a real study's privacy budget.
BEGIN;
DO $$
BEGIN
    IF current_database() NOT IN ('participant_privacy', 'participant_privacy_demo') THEN
        RAISE EXCEPTION 'Wrong database: choose the intended synthetic-only application database';
    END IF;
    IF current_setting('participant_privacy.confirm_synthetic_reset', true) IS DISTINCT FROM 'yes' THEN
        RAISE EXCEPTION 'Explicit synthetic-only reset confirmation is required';
    END IF;
END $$;
DELETE FROM release_review_item;
DELETE FROM release_review;
DELETE FROM privacy_release;
DELETE FROM population_histogram;
DELETE FROM demo_population_summary;
DELETE FROM privacy_budget;
DELETE FROM source_selection;
DELETE FROM measurement_visibility;
DELETE FROM measurement_revision;
COMMIT;
RESET participant_privacy.confirm_synthetic_reset;
