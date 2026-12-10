-- Existing accounts remain participants. No administrator is created automatically.
ALTER TABLE app_user ADD COLUMN account_role VARCHAR(16) NOT NULL DEFAULT 'PARTICIPANT';
ALTER TABLE app_user ALTER COLUMN participant_id DROP NOT NULL;
ALTER TABLE app_user ADD CONSTRAINT app_user_role_mapping CHECK (
 (account_role='PARTICIPANT' AND participant_id IS NOT NULL)
 OR (account_role='ADMIN' AND participant_id IS NULL)
);
