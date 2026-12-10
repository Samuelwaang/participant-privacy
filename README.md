# Participant Privacy — maintainer guide

A Spring Boot and React application that lets authenticated research participants compare their own score with saved, differentially private population statistics. Administrators configure measurements, select source snapshots, review privacy costs, generate drafts and publish comparisons.

**Current scope: synthetic-data proof of concept.** The source adapter deliberately accepts only marked synthetic datasets. The privacy policy, source integration and deployment controls still need study-specific review before real participant use. This is not a claim of regulatory compliance or a production-certified differential-privacy implementation.

## Start here

- New developer: follow [local setup](#local-setup-windows--powershell), then [architecture](#architecture-and-code-map).
- Changing release behavior: read [privacy invariants](#privacy-model-and-invariants) before editing code.
- Testing: see [verification](#verification).
- Troubleshooting or resetting the demo: see [operations](#operations-and-troubleshooting).
- Detailed feature walkthrough: [multiple measurements and releases](docs/MULTI_MEASUREMENT_REVIEW.md).

This README describes the current implementation. Older walkthroughs may contain historical descriptions; use the source code and migrations to resolve discrepancies.

## Stack and local addresses

| Component | Implementation |
| --- | --- |
| Backend | Java 17, Maven wrapper, Spring Boot, Spring Security, Spring Data JPA |
| Database | PostgreSQL; explicit Flyway migrations; H2 for ordinary integration tests |
| Privacy calculations | Apache Commons Math Laplace sampler backed by `SecureRandom` |
| Frontend | React, TypeScript, Vite; native SVG plots |
| Browser tests | Playwright/Chromium with synthetic mocked API responses |
| Participant UI | http://127.0.0.1:5173/ |
| Admin UI | http://127.0.0.1:5173/admin |
| Backend | http://127.0.0.1:8081 |
| Browser-test server | http://127.0.0.1:5187 — started only by tests |

Dependency versions are defined in [pom.xml](pom.xml), [frontend/package.json](frontend/package.json) and the frontend lockfile. Use `npm ci` to reproduce locked frontend dependencies. Install a Node.js version compatible with the pinned Vite version. Maven and browser installation require network access on first setup.

## Local setup (Windows / PowerShell)

Run commands from the project root unless stated otherwise. Install JDK 17 with `JAVA_HOME` set, PostgreSQL with pgAdmin, and Node.js/npm. The supplied scripts use PowerShell and Windows command wrappers.

### 1. Create the local application database

Skip creation of any role/database that already exists. In pgAdmin, connect as a PostgreSQL administrator to `postgres`. Create a local login with a password you choose:

```sql
CREATE ROLE participant_app WITH LOGIN PASSWORD 'replace-with-your-own-password';
```

Run this database creation statement separately, outside a transaction:

```sql
CREATE DATABASE participant_privacy OWNER participant_app;
```

Do not commit actual passwords or put them into screenshots/test fixtures. The scripts prompt for database passwords without printing them. The database login is separate from website admin/participant accounts.

### 2. Create and seed the separate source database

1. Run [01-create-source-database.sql](database/01-create-source-database.sql) against `postgres`, once.
2. Open Query Tool on **participant_source_demo** as the database administrator and run [02-seed-source.sql](database/02-seed-source.sql).
3. Optionally run [03-extend-synthetic-demo.sql](database/03-extend-synthetic-demo.sql) against that same source database to demonstrate multiple measurements and an updated snapshot.

The seed grants `participant_app` SELECT access to the source tables. It generates invented scores; no real participant data is required.

### 3. Apply application migrations and create an administrator

With the backend stopped:

```powershell
.\migrate.ps1
.\create-account.ps1 -Admin
```

Migration updates structure, not release results or budget spending. Normal startup validates the schema; it does not apply pending migrations or generate releases. If a pre-migration legacy database already contains tables but has no Flyway history, back it up and follow [OPERATIONS.md](docs/OPERATIONS.md) before using `-AdoptExisting`. Do not use adoption or delete migration history to bypass a failed migration.

The account command prompts for a username and temporary password. There is no default admin password. Temporary passwords expire after 24 hours and require a first-login change; the permanent password does not have that temporary expiry.

### 4. Start both applications

Backend terminal:

```powershell
.\run.ps1
```

Frontend terminal:

```powershell
cd frontend
npm.cmd ci
npm.cmd run dev
```

Open `/admin`, sign in, change the temporary password, and sign in again. The admin path is deliberately not linked from the participant page; backend role checks provide the actual security.

Initialize the illustrative budget in the admin panel. Configure the measurements, select preparation snapshots, and explicitly generate/publish a comparison. Create a participant account through **Manage accounts**, mapping it to a source ID such as `demo-003`. Deliver temporary credentials manually. Participants have no comparison until a suitable release is published and their measurement is visible.

## Configuration and database boundaries

The active local profile is `source-demo`; `run.ps1` selects it. See [application-source-demo.properties](src/main/resources/application-source-demo.properties).

| Variable | Default / purpose |
| --- | --- |
| `DB_URL` | `jdbc:postgresql://localhost:5432/participant_privacy` |
| `DB_USERNAME` | `participant_app` |
| `DB_PASSWORD` | Required; scripts prompt when absent |
| `SOURCE_DB_URL` | `jdbc:postgresql://localhost:5432/participant_source_demo` |
| `SOURCE_DB_USERNAME` | `participant_app` |
| `SOURCE_DB_PASSWORD` | Falls back to `DB_PASSWORD` |
| `SOURCE_SNAPSHOT_ID` | `dummy-v1`, fallback for the default measurement before a saved selection |
| `SESSION_COOKIE_SECURE` | `false` for local HTTP; enable for an HTTPS deployment |

Environment variables are scoped to the terminal/process. If pgAdmin and the app show different data, check the backend terminal's `DB_URL`. Changing the database name passed to the migration guard does not itself change the connection URL. For another application database, set both:

```powershell
$env:DB_URL = 'jdbc:postgresql://localhost:5432/participant_privacy_demo'
.\migrate.ps1 -DatabaseName participant_privacy_demo
```

The named database must already exist. Use the same environment when provisioning and starting the app.

### Source database: original invented measurements

Under the `synthetic_source` schema:

| Table | Contents |
| --- | --- |
| `participants` | Shared participant-ID registry |
| `dataset_snapshots` | Snapshot ID, measurement ID, declared fixed population count, synthetic flag |
| `participant_measurements` | One original score per participant per snapshot |

The initial script creates `dummy-v1` for `simulated-score`. The extension adds `dummy-v2` for that measurement and `dummy-wellbeing-v1` for `simulated-wellbeing`. All have 500 invented contributions. Snapshots are explicitly created by seed scripts, not by selecting or publishing in the UI.

A **measurement** identifies what is measured. A **snapshot** identifies a fixed version of its source data. A **release** contains protected statistics generated from that snapshot with frozen settings. Preserve published source snapshots: the app retrieves the participant's own score from the same source version as the published population comparison.

### Application database: accounts, configuration and protected releases

| Tables | Purpose |
| --- | --- |
| `app_user` | Account roles, participant mappings, password hashes and session-revocation metadata |
| `measurement_revision`, `measurement_visibility` | Saved future-release settings and participant visibility |
| `source_selection` | Preparation snapshot selected separately for each measurement |
| `demo_population_summary` | Saved release identity/metadata and nullable protected mean |
| `population_histogram` | Saved protected bin counts when percentile is selected |
| `privacy_release` | Charge, frozen definition, generation/publication operator and timestamps |
| `privacy_budget` | One shared cumulative allowance and recorded spending |
| `release_review`, `release_review_item` | Durable review tokens and reviewed measurement/snapshot identities |
| `flyway_schema_history` | Applied migration history |

Raw population scores are read into backend memory, not copied into the application database. Participant IDs, internal source fingerprints and metadata are still sensitive operational information; do not describe this database as containing no participant-linked information.

## Architecture and code map

Backend packages live under [src/main/java/com/example/participant_privacy](src/main/java/com/example/participant_privacy).

| Area | Main responsibilities |
| --- | --- |
| `auth/`, `config/SecurityConfig.java` | Session login, password change, roles, fresh account checks, CSRF and account management |
| `source/JdbcPopulationSource.java` | Read-only source SQL, catalog discovery and validated snapshot reads |
| `source/PopulationSnapshot.java` | Immutable contributions and internal source fingerprint |
| `source/SnapshotSelectionService.java` | Validate and persist per-measurement preparation selections |
| `release/MeasurementDefinition.java`, `MeasurementSettings.java` | Bounds/bins, statistic selection, epsilon, revision signatures and visibility |
| `privacy/DifferentialPrivacy.java` | Clipping and Laplace mechanisms |
| `privacy/ProtectedHistogram.java` | Histogram validation and approximate percentile calculation |
| `release/ReleaseService.java` | Budget lock, generation, ledger integrity, publication, legacy adoption and saved-draft inspection |
| `release/ReleaseWorkflowService.java` | Reviewed batches, expiry/ownership, source checks, atomic generation/publication and retry reuse |
| `privacy/PopulationSummaryService.java` | Latest published comparison and authenticated participant's source score |
| `admin/`, `comparison/` | HTTP adapters; they delegate calculations and persistence to services |
| `operations/` | Explicit migrations, diagnostics and local command entry points |

Frontend code is in [frontend/src](frontend/src):

- `main.tsx`: participant dashboard, measurement picker and conditional comparison cards.
- `MiniComparisonPlot.tsx`: compact SVG plots using returned values only; no inferred distribution or extra release.
- `AuthGate.tsx`, `authApi.ts`: sign-in/password flow and session/CSRF requests.
- `AdminPanel.tsx`: budget setup, accounts, release workflow and history.
- `MeasurementWorkflow.tsx`: one card with clickable gated steps and Back/Next navigation; one measurement editor visible at a time.
- `MeasurementEditor.tsx`: future settings and mean/percentile/both selection.
- `SavedDrafts.tsx`: reopen and publish saved drafts without recreating the review.
- `ParticipantAccounts.tsx`: participant provisioning and account access controls.

Vite proxies `/api` to the backend on port 8081 during normal development. Spring does not automatically serve the React build. Production hosting must serve the built frontend with an SPA fallback for `/admin` and proxy `/api` appropriately.

## Release lifecycle

1. **Select data:** discover available source measurements; save settings; choose a snapshot for each included measurement. Participant visibility is separate from inclusion in a release.
2. **Validate:** check source IDs, finite values, contribution uniqueness, measurement identity and declared population count. No noise or charge is produced.
3. **Review:** return itemized statistics/settings and incremental cost. Reviews belong to the creating administrator and expire after 30 minutes before generation. Review does not reserve budget.
4. **Generate:** recheck source fingerprints, settings and available budget under a shared database lock. Save protected results and ledger charges atomically across the reviewed measurements. Drafts have already spent their budget.
5. **Publish:** make saved results available. No new noise or privacy charge. Workflow publication is atomic across the reviewed group.

A saved `(measurement, dataset version)` is reused, not resampled. Future settings edits cannot overwrite it. Reviewing that version again recovers its original settings and statistics at zero additional cost. Renaming unchanged source data to obtain new noise is not an acceptable update strategy.

The **Saved drafts** panel can publish an individual saved release using its original source version, even if preparation selection has moved elsewhere. It leaves that selection unchanged. Publishing a previously unpublished older draft makes it the latest comparison; successful publication retries retain the original timestamp and do not reorder releases. Hidden measurements remain hidden until visibility is explicitly enabled.

Participant reads use the latest published release per measurement, independently of preparation selection. Reading, refreshing, drawing plots and calculating a percentile from the same protected histogram do not generate noise or charge budget.

## Privacy model and invariants

The demo assumes a fixed, public population size and **replace-one adjacency**, with one finite contribution per participant per measurement snapshot. It protects changes to a person's contribution under that model; it does not claim to hide study membership or the published population size. The participant is included in the population comparison.

For public clipping bounds `L` and `U`, population size `n`, and mean allocation `epsilon_mean`:

```text
clipped score = min(U, max(L, score))
mean sensitivity = (U - L) / n
protected mean = clipped-data mean + Laplace(0, (U - L) / (n * epsilon_mean))
```

The implementation clamps the resulting protected mean back to the configured bounds as post-processing.

For the histogram, public bin boundaries are fixed before reading private values. One replaced contribution can move between two bins, so the whole histogram's L1 sensitivity is 2:

```text
protected bin count = max(0, original bin count + Laplace(0, 2 / epsilon_histogram))
```

Independent noise is drawn for every bin, including empty bins. The epsilon allocation applies to the whole histogram, not each bin. Percentiles sum protected counts below the score and interpolate within its bin, divided by total protected count. This assumes uniformity inside a bin and estimates a CDF position, not an exact tie-aware rank. An all-zero protected histogram returns an unavailable percentile; never resample to force a result.

| Selected statistics | Generated output | New-release cost |
| --- | --- | --- |
| Mean only | Protected mean; no histogram | Mean epsilon |
| Percentile only | Protected histogram; mean stored as NULL | Histogram epsilon |
| Both | Both statistics | Sum of allocations |

One conservative ledger sums charges across measurements and versions. It does not automatically treat separate snapshots or measurement names as independent populations. Publishing or abandoning a draft does not refund generation spending. Deleted records do not undo disclosures. Historical spending must be reviewed explicitly; a budget is not a monthly quota that automatically renews.

**Preserve these invariants when changing code:**

- Participant identity comes from the authenticated account, never a client-supplied participant ID.
- Account access controls protect personal scores; DP protects population outputs. Neither replaces the other.
- Use `SecureRandom` for application sampling. Deterministic noise belongs only in tests.
- Do not log raw contributions, credentials or draft numerical results.
- Do not sample during startup, participant reads, validation, publication or retries.
- Keep budget charges/results in the same transaction and retain the shared budget lock and integrity checks.
- Freeze settings into releases, and verify that published source data has not changed.
- Preserve signatures/backward compatibility when changing serialized definitions.

This remains a floating-point educational mechanism, not a hardened DP library. Privacy definition, numerical robustness, population selection, public metadata, bounds/bin selection, composition and release policy need specialist review for real use. Do not infer production privacy guarantees from passing functional tests.

## Authentication and API orientation

Session cookies are HttpOnly and SameSite=Lax, with a 20-minute idle timeout in the local profile. No JWT is required by the current design. Passwords are hashed with bcrypt. Account disable/reset and credential-version changes revoke access at subsequent authenticated requests. The initial authentication limiter is in-memory and requires deployment-specific consideration for proxies/multiple instances.

| Routes | Purpose |
| --- | --- |
| `/api/auth/csrf`, `/api/auth/login`, `/api/auth/me`, `/api/auth/password`, `/api/auth/logout` | Authentication/session lifecycle |
| GET `/api/comparison/measurements` | Visible participant measurement choices |
| GET `/api/comparison/me?measurement=...` | Own score and published protected comparison |
| `/api/admin/accounts` | Participant account management; admins created locally |
| `/api/admin/overview`, `/api/admin/policy` | Shared allowance, history and initial policy |
| `/api/admin/measurements`, `/api/admin/measurement`, `/api/admin/measurements/visibility` | Catalog, revisions and visibility |
| `/api/admin/snapshots/...` | Validation and preparation selection |
| `/api/admin/workflow/review`, `/generate`, `/publish` | Reviewed batch workflow; latter two share the `/api/admin/workflow` prefix |
| GET `/api/admin/releases/{id}/saved` | Frozen metadata only, with no-store caching |
| POST `/api/admin/releases/{id}/saved/publish` | Direct saved-draft publication |
| GET `/api/health` | Responsiveness; not a complete database readiness check |

All admin operations require an authenticated ADMIN with completed password setup and fresh account-state checks. Mutations require CSRF protection. See controllers for exact request bodies and additional legacy command-compatible routes. Backend enforcement is required even when the UI hides a control.

## Verification

Run checks appropriate to your changes. Tests must not use the live demo/production database for destructive setup.

```powershell
# Java unit, H2 integration and real HTTP-session tests
.\mvnw.cmd test

# Real PostgreSQL tests: starts/stops its own disposable local cluster
.\test-postgres.ps1

# Frontend type check and production build
npm.cmd --prefix frontend run build

# Browser test type check and execution
npm.cmd --prefix frontend run test:browser:types
npm.cmd --prefix frontend run test:browser
```

`test-postgres.ps1` defaults to `C:/Program Files/PostgreSQL/18/bin`; override `-PostgresBin` if your installation differs. It supports `-MavenCommand` and verifies a marked, disposable cluster. Do not manually point its destructive test suite at the normal database. Ordinary Maven tests skip optional PostgreSQL tests without their test environment.

First-time browser installation:

```powershell
cd frontend
npm.cmd ci
npx.cmd playwright install chromium
```

Browser tests use the real React app but **mock the API**, not the real Spring Boot/PostgreSQL stack. They cover statistic choices, draft recovery after reload, publication retries, participant cards/plots and the restricted admin screen. They are not evidence of backend authorization or mathematical DP correctness. The dedicated test server has no backend proxy, refuses reuse of an existing server and fails unknown API routes. Details: [browser-test README](frontend/browser-tests/README.md).

Use `test:browser:headed` to watch the browser and `test:browser:report` to open results. Failed runs retain traces/screenshots in ignored `frontend/test-results` and `frontend/playwright-report` directories.

For a synthetic utility experiment:

```powershell
.\accuracy-report.ps1
```

This writes `reports/synthetic-accuracy/REPORT.md`; it is not an approved epsilon-selection policy. Generated `target/`, `frontend/dist/`, `frontend/node_modules/` and `work/` contents are not source. `work/` can contain temporary PostgreSQL clusters, logs and development previews.

## Operations and troubleshooting

### Updating code and schema

Stop the backend before migrating/restarting. Add a new numbered SQL file under [db/migration](src/main/resources/db/migration) for schema changes; never edit an already-applied migration. Current migrations V1–V7 cover base tables, histogram boundaries, roles, settings revisions, source selection, review/visibility storage and statistic selection. Saved-draft management and browser tests require no migration beyond V7.

```powershell
.\migrate.ps1
.\run.ps1
```

Read-only diagnostics: `./release.ps1 -Action diagnose`. The local release CLI also supports `status`, `initialise-policy`, `adopt-legacy`, `generate`, and `publish -ReleaseId ...`; generation is oriented around the default measurement. Prefer the admin workflow for multiple measurements. Account recovery: `./create-account.ps1 -ResetPassword`.

### Reset synthetic demo data only

The reset removes releases, protected results, budgets, reviews, measurement overrides, visibility overrides and snapshot selections. It preserves accounts/passwords, source data, schema and migration history. IDs need not restart at 1. The default measurement still exists through application defaults.

1. Stop the backend and keep any demo results you want to retain.
2. Ensure current migrations are applied.
3. In pgAdmin, open Query Tool on the application database the backend actually uses (`participant_privacy` or `participant_privacy_demo`), not the source database.
4. Run the following in that session:

```sql
ROLLBACK;
SET participant_privacy.confirm_synthetic_reset = 'yes';
```

5. Execute the **entire** [reset-synthetic-demo.sql](database/reset-synthetic-demo.sql) in the same session, with no partial selection highlighted.
6. Verify:

```sql
SELECT current_database() AS database,
       (SELECT count(*) FROM public.privacy_release) AS releases,
       (SELECT count(*) FROM public.privacy_budget) AS budget_records;
```

Both counts should be zero. Restart and reload `/admin`; initialize a new illustrative policy. No migration is needed after resetting. The script guards the database name and requires explicit confirmation, but cannot establish whether you have previously disclosed real data: never use it to replenish a real study's budget.

### Common problems

| Symptom | Check |
| --- | --- |
| Missing `release_review_item` or another application table | Run pending migrations against the correct app database |
| `current transaction is aborted` | Run `ROLLBACK;`; resolve the first SQL error before retrying |
| Reset appears ineffective | Confirm current DB, `DB_URL`, whole-script execution and COMMIT; reload the UI |
| No published comparison | Draft may not be published; measurement may be hidden; participant may be absent from its published snapshot |
| Additional measurement not listed for setup | Already configured measurements live in the main dropdown; new ones require source catalog entries |
| Source snapshot changed | Restore its original immutable data; do not overwrite results or resample under the same version |
| Budget exhausted | Reuse published outputs; new publication of saved drafts costs zero; do not delete the ledger |
| Browser tests cannot bind 5187 | Stop the process using that test port; tests intentionally refuse server reuse |
| Temporary password expired | Issue a replacement; the website account password and database password are different credentials |

## Before real-data deployment

Work that remains includes a real source adapter/import contract, stable source versioning, approved participation/missing-data/repeated-visit rules, reviewed DP mechanisms and privacy accounting, and appropriate data governance for IDs and raw-source storage. The current synthetic flag must not simply be bypassed as a substitute for that work.

Deployment work includes HTTPS/secure cookies, restricted database credentials, secret management, connection pooling/session strategy, proxy-aware rate limits, monitoring, tested backup/restore of ledger/results/source versions, operational audit procedures and account recovery. Long-running generation still executes within an HTTP request; durable background jobs and real-stack browser tests are possible future improvements.

Agree with the PI/data owner on measurement meaning, units, bounds, bins, population definition, which results participants should receive, epsilon allocations/total allowance and release timing. Implementing configuration controls does not approve those choices.

## Further reading within this project

- [Administrator panel](docs/ADMIN_PANEL.md)
- [Current multi-measurement and saved-draft implementation](docs/MULTI_MEASUREMENT_REVIEW.md)
- [Authentication walkthrough](docs/AUTHENTICATION.md)
- [Release workflow and accounting](docs/RELEASE_WORKFLOW.md)
- [Operations, migrations and PostgreSQL testing](docs/OPERATIONS.md)
- [Browser tests](frontend/browser-tests/README.md)

When handing off changes, describe the behavior, privacy/accounting implications, migration requirement, tests actually run and known limitations. Keep this README and the relevant walkthrough current alongside code changes.
