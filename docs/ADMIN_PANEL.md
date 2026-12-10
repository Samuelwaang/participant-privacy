# Administrator panel

Open http://127.0.0.1:5173/admin directly when the frontend and backend are running. There is deliberately no admin link on the participant website. The URL is not a security boundary: every `/api/admin/**` endpoint requires an authenticated ADMIN account, a completed first-password change, and fresh validation of the account's enabled status, role and credential version. POST requests also require a session CSRF token.

See [Multiple measurements and guided releases](MULTI_MEASUREMENT_REVIEW.md) for the current workflow, file-by-file review and synthetic reset instructions.

## First use

1. Stop the backend and back up the application database. Run `./migrate.ps1` to apply pending migrations, including V3 (administrator roles) and V4 (measurement revisions), V5 (source selection), and V6 (measurement visibility and durable release reviews). If the database has never been adopted into migration management, follow `docs/OPERATIONS.md` and use `./migrate.ps1 -AdoptExisting` after reviewing the legacy schema. Existing accounts remain participants; saved releases and budget amounts are preserved.
2. Run `./create-account.ps1 -Admin`. Supply a unique username and a temporary password of at least 12 characters. This creates a separate administrator account without a source participant ID. There is no default administrator, public registration, or HTTP role-promotion endpoint.
3. Start the backend with `./run.ps1` and the frontend with `npm run dev` in `frontend`. Open `/admin`, sign in, change the temporary password, then sign in again. Temporary passwords expire after 24 hours. `./create-account.ps1 -ResetPassword` resets either account type without changing its role.

## Available controls

- **Validation:** validate all included source snapshots before reviewing combined cost. Validation generates no noise and spends no privacy budget.
- **Initial policy:** set total epsilon and historical epsilon once. Existing policies are displayed read-only. Historical spending represents prior disclosures not already covered by saved releases that will be adopted. Do not double-count these. The values are explicitly illustrative, pending approved privacy rules.
- **Measurement settings:** configure each available measurement's label, units, bounds, histogram boundaries and epsilon allocations. Saving appends a revision and costs no epsilon. New measurements start hidden; enable participant visibility separately. Use study-defined bounds and bins rather than choosing them by inspecting private values.
- **Guided release:** select preparation snapshots and included measurements, validate, review the itemized combined cost, generate drafts, then publish. Review tokens expire after 30 minutes before generation. The backend checks settings and source fingerprints again, locks the shared budget, and saves all results and charges atomically. Repeated generation reuses saved noise. Reviewing an already-generated snapshot recovers its original settings and results with zero additional cost, even if future settings have changed.
- **Record existing releases:** available when saved summaries are missing ledger entries. This invokes the existing all-or-nothing adoption workflow and charges their stored epsilon costs without resampling.
- **Publish:** separately confirm publication of an existing draft for the selected source snapshot. Publishing and viewing it spend no additional budget. Source fingerprint checks and ledger checks still apply. Draft numerical outputs are not exposed in the panel.
- **History:** view release IDs, measurement, snapshot, state, cost, and who generated/published each release with local timestamps. Publication retries preserve the original publisher and publication time. Generation and publication record the signed-in account as the operator; the browser cannot choose a different audit identity.

There is no budget-reset, account-deletion, noise-regeneration, database-migration, or administrator-creation button. Database migration and account bootstrap remain local operations. The participant page offers a measurement picker for visible measurements and rejects administrator accounts, which have no participant mapping.

## Files and request flow

`frontend/src/main.tsx` selects the separate `/admin` view. `AuthGate.tsx` handles login, required password change, role checks and logout. `AdminPanel.tsx` renders controls and uses `authApi.ts` for CSRF-protected changes.

`SecurityConfig` checks ADMIN authority before requests reach `AdminController`. Every controller operation calls `AccountService.administratorName` to recheck the current account, including revocation of sessions after a reset or disable. `AdminController` delegates all release changes to `ReleaseService`; it does not implement a second privacy mechanism. The new configurable initial-policy overload validates the requested allowance and preserves the existing immutable-policy behavior.

`UserAccount` persists ADMIN/PARTICIPANT, and `AccountPrincipal` grants either that role or CHANGE_PASSWORD. V3 adds the column with a PARTICIPANT default, allows a null participant mapping for admins, and constrains valid role/mapping combinations. `ProvisionAccountRunner` accepts the local script's admin flag.

## Validation and deployment

`AdminIntegrationTests` uses real HTTP sessions against an isolated H2 database to test role restrictions, first-password changes, CSRF enforcement, policy validation and immutability, stale release plans, saved-noise reuse, publication, authenticated audit identity, and account revocation. PostgreSQL migration tests verify old accounts retain their role and the new mapping constraints work on PostgreSQL.

For deployment, serve the React app with an SPA fallback for `/admin` and proxy `/api` to Spring Boot on the same origin. The backend alone does not serve the React page. Use HTTPS and secure session cookies as described in the existing authentication documentation. This panel does not by itself make the synthetic-data project ready for real participant data.

## Settings revisions and review safety

`MeasurementEditor.tsx` validates the editor form and requires acknowledgement before saving. The server independently validates every definition. `MeasurementSettings` stores revisions through `MeasurementRevisionRepository` in the V4 `measurement_revision` table. Until the first saved revision, server configuration provides defaults. After a save, the newest revision for the configured measurement overrides those defaults and survives restarts; both HTTP and command-line generation use it. Diagnostics also honor saved revisions.

Saving a revision takes the same database budget lock as generation. An expected-settings signature prevents stale edits from overwriting another administrator's changes. Generation checks the reviewed signature and snapshot again and rechecks the budget under the lock. Existing summary, histogram and ledger rows are never edited by a settings change. A saved snapshot cannot be regenerated with changed settings; use a genuinely new, reviewed source version when appropriate, rather than renaming an unchanged dataset to obtain new noise. Editing settings does not reset the policy or refund spending.

The first release-generation review is based on configured metadata and current ledger state. It is not a numerical preview. Raw participant values and draft protected statistics remain absent from the admin response. The existing privacy definition and illustrative accounting rules still require approval before real-data use.

## Participant account management

At `/admin`, select **Manage accounts**. You can manage participant accounts without running a provisioning command:

1. Enter a login username and the exact source participant ID. Confirm that the mapping belongs to the intended participant, then select **Create and issue temporary password**. The server checks the shared source participant registry and refuses duplicate usernames or participant mappings. A participant still needs a score in the published snapshot to view that measurement comparison.
2. Copy or reveal the generated temporary password and deliver it using the study's approved communication channel. The password is displayed only after creation/reset; it cannot be retrieved later. The display clears after five minutes, dismissal, or closing account management. Only its bcrypt hash is saved. The password expires after 24 hours and must be changed at first login. No email or message is sent automatically.
3. Search by username or page through accounts (25 per page). Status distinguishes active, disabled, password change required, and expired temporary passwords.
4. **Reset password** issues a new temporary password and revokes existing sessions. Enable a disabled account before resetting it.
5. **Disable** blocks login and existing sessions. **Enable** restores login eligibility without restoring old sessions or extending temporary-password expiry.
6. **Revoke sessions** blocks existing sessions at their next authenticated request. It does not change the password, so the participant can sign in again.

The linked participant ID cannot be edited here. Account deletion and administrator-account changes are not exposed. Administrator bootstrap/recovery still uses the local provisioning script. These operations do not generate statistics or spend privacy budget.

Implementation: `ParticipantAccounts.tsx` provides the forms, list, confirmations, and temporary-password display. `ParticipantAccountController` exposes administrator-only `/api/admin/accounts` routes. `AccountService` rechecks current administrator access for every operation, generates passwords with `SecureRandom`, validates source mappings, and returns explicit response objects without hashes. `UserAccount` increments its credential version on access changes and session revocation. Its existing database row version prevents stale or concurrent updates from silently overwriting a newer account change; refresh the list after a conflict.

All changes require CSRF protection. Password responses use `Cache-Control: no-store`; the frontend does not put credentials in local/session storage. Account management reuses existing account columns and adds no account-table migration. Apply all pending project migrations before starting the current app. Restart the backend and refresh the frontend after updating the code.

## Source snapshot selection

Each measurement card distinguishes its saved settings, selected preparation snapshot and currently published comparison. Choose a snapshot and select **Use snapshot**. The server validates it and persists the selection without generating or publishing anything. Additional measurements need their own selection; the default measurement can fall back to the server-configured snapshot.

**Validate and review cost** validates all included snapshots and creates the combined review. Selection, settings changes and generation share the budget lock; a changed source or stale settings require a new review. Only synthetic source snapshots are supported by the current adapter.

Participant comparisons use each measurement's most recently published release. Selecting or generating another snapshot does not switch participants to it. Publication changes the comparison on the next request. Repeating publication preserves the original publication time and does not roll back the current comparison.

Retain original source snapshots: missing or changed published data is rejected. A participant absent from a published snapshot sees comparison unavailable. Account creation checks the shared participant registry independently of snapshot selection.

`MeasurementWorkflow.tsx` provides the controls; `SnapshotSelectionService` stores per-measurement selections; `JdbcPopulationSource` lists and reads source snapshots; `PopulationSummaryService` independently resolves published comparisons. See the linked review guide for all new endpoints, files and test instructions.
