# Diagnostics, migrations and PostgreSQL testing

These operations use the existing synthetic-data configuration. The implementation does not change the approved privacy definition or epsilon policy. No live database was migrated as part of developing this feature.

## Diagnose a missing comparison

From the project folder:

```powershell
.\release.ps1 -Action diagnose
```

This runs without Spring's application context or Hibernate. It can therefore diagnose a missing schema before the normal web application can start. It reads application metadata and the selected source snapshot, but does not generate noise, create a policy, adopt results, publish, or change budget amounts. It prints no participant scores, IDs, fingerprint, or saved statistical values. It does not require an operator name.

The command reports the first blocking condition and a next action:

| Code | Meaning |
|---|---|
| APP_DATABASE_UNAVAILABLE | Check application database connection settings |
| SCHEMA_UNAVAILABLE | Tables/columns or permissions need migration review |
| SOURCE_UNAVAILABLE_OR_INVALID | Source connection, snapshot, synthetic flag, measurement or count is invalid |
| POLICY_MISSING | Review the demo policy/history, then explicitly initialise |
| LEDGER_WITHOUT_POLICY / LEDGER_MISMATCH | Restore consistent records; never reset expenditure |
| LEGACY_ADOPTION_REQUIRED | Saved summaries have not yet been charged to the ledger |
| RELEASE_MISSING | No saved result for the selected snapshot; generation will cost the stated epsilon |
| BUDGET_EXHAUSTED | Insufficient allowance for a new result |
| SOURCE_CHANGED | The saved release fingerprint does not match the selected snapshot |
| HISTOGRAM_MISSING / HISTOGRAM_INVALID | Restore or investigate incomplete/corrupt saved results |
| DRAFT | Shows the exact publication command and release ID |
| READY | Matching release is published; viewing costs nothing further |

A complete existing draft can still be published with no remaining budget. A published matching release remains readable at zero allowance. Diagnostics describe a point-in-time operational check, not a security certification. Avoid running them concurrently with administrative mutations when investigating inconsistent records; rerun after those operations finish. The authoritative generation/publication operations still use their transactional lock.

Migration history is reported separately. READY describes the comparison records, not a guarantee that every migration or deployment check has passed. Connection failures before settings can be loaded still produce a command failure rather than a formatted report.

## Explicit schema migrations

Normal startup now uses `spring.jpa.hibernate.ddl-auto=validate`. It will not change tables. Flyway runs only through the explicit migration command; there is no automatic baseline or clean operation.

New migration files:

- V1 creates the five existing application tables without creating any policy or statistical result.
- V2 adds nullable histogram bin boundaries. Existing NULL values retain the old equal-width interpretation.

For a new EMPTY application database that has already been created:

```powershell
.\migrate.ps1
```

For your existing application database:

1. Stop the backend and other administrator commands.
2. Back up the application database using your normal PostgreSQL backup process; keep its release/budget history intact.
3. Review the schema and the migration files. First rehearse adoption against a separate restored copy.
4. Run the explicit adoption command:

```powershell
.\migrate.ps1 -AdoptExisting
.\release.ps1 -Action diagnose
.\run.ps1
```

`-AdoptExisting` concerns SCHEMA HISTORY. It is different from `release.ps1 -Action adopt-legacy`, which records the privacy costs of existing statistical outputs.

The supported legacy starting point is the project's five known application tables, including the budget ledger. Histogram boundaries may already exist or may be absent. Adoption checks table/column names and expected column types/capacities before writing the baseline. Unknown, partial, or older schemas require a reviewed migration; the tool does not guess missing account or privacy history. These checks are not an exhaustive database audit.

The explicit baseline is version ZERO, so V1 and V2 still execute. Existing tables are preserved by V1; V2 never alters counts. Flyway records migration checksums and does not rerun successful migrations. Do not edit an applied migration: add a new version instead. If a migration fails after baseline creation, investigate the failure and repair the schema through a reviewed change; do not erase history or privacy-budget records.

The command defaults to the configured DB_URL and checks that the actual database name is participant_privacy. For a disposable rehearsal copy, set DB_URL and pass `-DatabaseName your_copy_name`. It refuses postgres and participant_source_demo. Source tables and source seeding scripts are not migrated by this command. Passwords are prompted for or read from DB_PASSWORD, never passed as command arguments.

## PostgreSQL integration tests

The ordinary `mvnw.cmd test` suite continues to use temporary H2 databases. PostgreSQL-specific tests are explicitly skipped without PP_TEST_URL; a skipped test is not a PostgreSQL pass.

Run:

```powershell
.\test-postgres.ps1
```

Requires JDK 17+, Maven, and PostgreSQL binaries. The default binary path is C:/Program Files/PostgreSQL/18/bin; override `-PostgresBin` for another installation. `-MavenCommand` can select another installed Maven executable.

The script creates a NEW cluster under work/pg-test-<random ID>, binds only to 127.0.0.1 on an available random port, creates pp_test, runs the tests, and stops that cluster in a finally block. It never connects to your normal PostgreSQL server. No Docker daemon is required. Local trust authentication is used ONLY for this short-lived synthetic test cluster; other local processes could access it while it runs. Do not use this configuration for real data.

Tests verify a special cluster marker, database name, loopback host and non-default port before destructive operations. Test tables/schemas are reset only inside that isolated cluster. Logs and the stopped cluster are retained under ignored work/ for troubleshooting. If execution is forcibly terminated, check the recorded test directory and stop that exact test cluster with pg_ctl; never stop your ordinary server by mistake.

Coverage includes:

- fresh migrations, reruns, explicit legacy adoption and refusal of unknown schemas or incorrect legacy column types;
- unchanged account hashes, credential versions, saved means/counts, publication state and spent epsilon;
- existing unequal boundaries and old NULL boundaries;
- foreign keys and unique account mappings;
- the actual PostgreSQL source reader and count/fingerprint checks;
- the existing nine release workflow tests, plus a PostgreSQL insert-failure test proving that saved results and the charge roll back together;
- Hibernate validation against the migrated PostgreSQL schema.

## Offline synthetic accuracy report

```powershell
.\accuracy-report.ps1
```

The simulation is in test code only. It does not start Spring, connect to either database, or create releases. It calls the application calculation code with deterministic test-only noise so results can be reproduced. Production still uses SecureRandom.

Outputs are reports/synthetic-accuracy/REPORT.md and results.csv. The report documents distributions, sample sizes, epsilon allocations, bin edges, seed, trial count, the exact percentile reference, and limitations. Each listed epsilon applies separately to the mean and histogram, so the equivalent complete release would cost twice that epsilon. This utility experiment does not approve an epsilon or prove differential privacy.
