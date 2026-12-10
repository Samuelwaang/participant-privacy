# Multiple measurements and guided releases — review guide

## What changed

The app now has one shared privacy allowance across multiple measurements. Each measurement has its own saved settings, preparation snapshot, participant visibility and published comparison. Existing releases keep their saved mean, histogram, bounds, epsilon, label and units.

The administrator workflow is **Select data → Validate → Review → Generate → Publish**. Validation creates a durable review token but spends no epsilon. The review lists every measurement's snapshot, population count, bounds, bins, mean epsilon, histogram epsilon, incremental charge and the combined charge. A saved release costs zero to reuse. If settings were edited after it was generated, recovery shows that release's original saved settings, not the new future settings.

Generation and publication are each transactional across all reviewed measurements. A failure in one rolls back that operation for the entire group. Generation and publication remain separate: generating spends the allowance and stores drafts; publishing makes results available without another charge. A generated draft is not refunded when an administrator goes back to selection or closes the browser.

## Files to review

- `release/MeasurementSettings.java`, `MeasurementVisibility.java`, `MeasurementVisibilityRepository.java`, and `MeasurementRevisionRepository.java`: per-measurement configuration and visibility. Additional measurements must exist in the synthetic source catalog. New measurements start hidden; the existing default retains its previous visible behavior. Definition changes append revisions rather than changing releases.
- `source/PopulationSource.java`, `JdbcPopulationSource.java`, and `SnapshotSelectionService.java`: reading and selecting a snapshot by measurement. The source stays read-only. Account creation now validates IDs against the shared source participant registry, so an account need not belong to the default measurement's selected snapshot.
- `release/ReleaseService.java`: measurement-specific generation/publication while retaining the single shared budget lock and legacy single-measurement command behavior.
- `release/ReleaseReview.java`, `ReleaseReviewRepository.java`, and `ReleaseWorkflowService.java`: durable, administrator-owned review tokens; validation fingerprints; 30-minute pre-generation review expiry; all-or-nothing generation/publication; idempotent retries. No raw participant scores are stored in these review records. Internal fingerprints are not returned to the browser.
- `admin/MeasurementWorkflowController.java` and `AdminController.java`: catalog, visibility and workflow endpoints. Existing administrator authorization and CSRF rules apply; every request also checks current account state.
- `privacy/PopulationSummaryService.java`, `comparison/ComparisonController.java`, and `config/SecurityConfig.java`: visible measurement choices and authorized per-measurement comparisons. A hidden measurement is blocked at the API as well as omitted from the picker. Each measurement reads the participant's own score from its most recently published snapshot.
- `frontend/src/MeasurementWorkflow.tsx` and `AdminPanel.tsx`: measurement configuration, visibility, per-measurement source selection, step indicators, cost review, progress messages and duplicate-submission guards. Settings and selected sources are locked in the UI while a review is active. A server review token additionally prevents duplicate sampling if a response is lost and retried.
- `frontend/src/main.tsx`: participant measurement picker. The existing compact score comparison remains the same for the selected measurement.
- `src/main/resources/db/migration/V6__multiple_measurement_workflow.sql`: visibility, review and review-item tables. Existing results and budget amounts are preserved.
- `src/test/.../ReleaseWorkflowTests.java` and `AdminIntegrationTests.java`: combined cost, visibility and API authorization, retries, expiry, ownership, changed data, saved-draft recovery, and rollback across measurements. The release tests are also inherited by the PostgreSQL suite.

## Start the updated app

Stop the backend first. From the project root:

```powershell
.\migrate.ps1
.\run.ps1
```

Start the frontend as usual in a separate terminal, or refresh it if already running. No application database was migrated or reset automatically during implementation.

## Add enough invented data to demonstrate multiple measurements

In pgAdmin, select **participant_source_demo** and open Query Tool. Run `database/03-extend-synthetic-demo.sql` after the original source seed has been applied. It adds:

- `dummy-wellbeing-v1`, measurement `simulated-wellbeing`, 500 invented scores.
- `dummy-v2`, measurement `simulated-score`, 500 different invented scores.

It preserves `dummy-v1` and existing values, and can be rerun without resampling data. The snapshot names and values are deliberately synthetic. This is an optional manual test-data step, not an application migration.

Refresh measurements in `/admin`. Configure `simulated-wellbeing` with clearly labelled demo settings, select its snapshot, enable visibility if desired, and include it with `simulated-score` in a review. With epsilon 1 for each mean and 1 for each histogram, two new measurements cost **4 epsilon total**. A later review reusing both costs **0**. A changed `simulated-score` snapshot with the old wellbeing release costs **2** more under that illustrative policy.

## Fresh-start test without deleting current releases (recommended)

Create a separate application database in pgAdmin, connected as a PostgreSQL administrator. Run this statement alone:

```sql
CREATE DATABASE participant_privacy_demo OWNER participant_app;
```

Stop the backend. In its PowerShell terminal:

```powershell
$env:DB_URL = 'jdbc:postgresql://localhost:5432/participant_privacy_demo'
.\migrate.ps1 -DatabaseName participant_privacy_demo
.\create-account.ps1 -Admin
.\run.ps1
```

This new application database starts without accounts, settings overrides, releases or a privacy policy; it reads the existing synthetic source. Create participant accounts through the admin panel. The original `participant_privacy` database remains unchanged. Do not create the same database again if it already exists.

To return to the original application database, stop the backend, then:

```powershell
Remove-Item Env:DB_URL -ErrorAction SilentlyContinue
.\run.ps1
```

## Reset the current dummy application database instead

Only do this when the application's releases are exclusively synthetic test data. Deleting a ledger does not undo disclosures or replenish a real study's privacy allowance.

1. Stop the backend and back up any demo results you want to keep.
2. In pgAdmin, open Query Tool on the intended **application database**, either `participant_privacy` or `participant_privacy_demo`. Do not select `participant_source_demo`.
3. Run this explicit confirmation in that same Query Tool session:

```sql
SET participant_privacy.confirm_synthetic_reset = 'yes';
```

4. Open and execute `database/reset-synthetic-demo.sql` in that session. It checks the target name and confirmation before deleting any rows. If an earlier attempt left an aborted transaction, run `ROLLBACK;` before retrying.
5. Restart the backend and reload `/admin`.

The script removes releases, means, histograms, budget policy/spending, review tokens, measurement overrides, visibility overrides and snapshot selections. It preserves accounts/passwords, migrations and all source data. ID sequences are not reset; empty release history and an uninitialized policy are the intended fresh state. Your existing admin can log in and begin from policy setup. No reset button is exposed in the web application.

## Limits retained deliberately

The source remains the synthetic adapter with one finite contribution per participant per measurement snapshot. Multiple measurements share a conservative sequential-composition ledger; the final privacy definition, populations and policy still need approval. This does not implement real-study imports, multiple independent study budgets, or an automated privacy-budget reset.

## Statistic selection (V7)

Each measurement's **Edit future release settings** form now includes **Statistics to release**: Mean only, Percentile only, or Mean and percentile. Only relevant epsilon fields are shown. Percentile uses the whole protected histogram; its epsilon is not charged per bin or per participant view.

- Mean only: generate and store the protected mean; charge mean epsilon; show own score, protected average and difference. No histogram is generated.
- Percentile only: generate and store the protected histogram; charge histogram epsilon; show own score and percentile. The saved mean is NULL, not zero, and no mean is calculated.
- Both: generate both statistics and charge their summed epsilon.

The review shows the selected statistics and combined charge across measurements. Missing statistics are omitted from the participant cards. An unavailable percentile from a selected histogram is still shown as unavailable, rather than pretending percentile was not selected.

Stop the backend and run `./migrate.ps1`, then restart with `./run.ps1`. V7 adds statistic selections to measurement revisions and saved releases, allows a missing mean, and stores frozen histogram configuration for draft recovery. Existing rows default to BOTH; existing signatures, protected results and charges are preserved. No reset is necessary.

Changing this selection affects future releases. A snapshot with a saved release still reuses that release's original statistic selection, even if current settings differ. The feature does not add or replace statistics on an existing release. Use a genuinely new dataset version when a new release is warranted.

Code: MeasurementDefinition computes selected-statistic cost and signatures; MeasurementRevision persists configuration; ReleaseService conditionally samples statistics; PopulationSummaryEntity freezes selection and settings; ReleaseWorkflowService recovers original settings; PopulationSummaryService and ComparisonController return only available comparisons. MeasurementEditor, MeasurementWorkflow and the participant dashboard display the choice. ReleaseDiagnostics also recognizes a deliberately absent histogram.

## Saved draft management

The **Saved drafts** section lists unpublished releases already stored in the application database. Choose one to inspect its original measurement label, units, snapshot, bounds, statistic choice, bins, epsilon allocations, recorded cost, creator and creation time. Numerical draft results and source fingerprints are not sent to the panel.

Confirm **Publish saved draft** to publish that exact saved release. This does not recreate a review, regenerate statistics, change current measurement settings, change preparation selection or charge epsilon. The source snapshot is loaded by the saved release's version and verified before publication. Missing or changed source data blocks publication. Publication of an older, never-published draft makes it the latest published comparison; the panel explicitly explains this. Repeating a successful publication preserves its original timestamp and operator.

The existing admin and CSRF protections apply. GET `/api/admin/releases/{id}/saved` returns frozen metadata with no-store caching. POST `/api/admin/releases/{id}/saved/publish` performs the locked, transactional publication. Visibility stays separate: publishing a hidden measurement does not make it visible. No draft deletion or budget refund is exposed.

Files: `SavedDrafts.tsx`, `AdminPanel.tsx`, `AdminController.java`, and `ReleaseService.java`. No additional migration is needed for this feature. Restart the backend and refresh the frontend. Tests cover original snapshot publication after preparation changes, source-integrity rejection, unchanged spending, no resampling, idempotency, metadata responses, participant exclusion and CSRF.
