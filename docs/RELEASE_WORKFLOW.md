# Demo measurement settings and controlled releases

This is a reviewable synthetic-data prototype, not a study-approved privacy policy.
No release is generated during startup, account provisioning, login, or page refresh.
Only a trusted local administrator can run the release commands below.

## Settings to review first

Edit `src/main/resources/application-source-demo.properties`. There is one active
measurement definition; this is not yet a multi-measurement administration screen.

| Setting | Illustrative default | Meaning |
| --- | --- | --- |
| demo.measurement.id | simulated-score | Must match source snapshot metadata |
| demo.measurement.label | Demo score | Participant-facing title |
| demo.measurement.units | points | Units beside score, mean and difference |
| demo.measurement.lower-bound / upper-bound | 0 / 100 | Clipping bounds for population calculations |
| demo.measurement.bin-boundaries | 0,10,20,30,40,50,60,70,80,90,100 | Public histogram edges |
| demo.measurement.mean-epsilon | 1 | Cost of the protected mean |
| demo.measurement.histogram-epsilon | 1 | Cost of the whole protected histogram |
| demo.budget.total-epsilon | 6 | Fixed demo ceiling, shared across all releases |
| demo.budget.historical-epsilon | 0 | Extra known historical cost not represented by saved summaries |

The ceiling 6 is an arbitrary example, not a recommendation. On a fresh database,
each mean/histogram pair costs 1 + 1 = 2, allowing three pairs. Existing releases
and historical charges reduce this allowance. There is no automatic monthly reset.
Before initialising, review any earlier outputs that were deleted or generated
outside this database; the application cannot infer their cost.

Edges must be finite, strictly increasing, and start/end at the clipping bounds.
Unequal widths work, for example `0,20,50,100`. Bounds and edges must be chosen
independently of private data unless their selection is separately protected.
Changing units changes the label only: it does not convert source values.

The mathematical demo assumes fixed, public population size, replace-one adjacency,
and one contribution per participant per snapshot. Mean Laplace scale is
`(upper - lower) / (population size * mean epsilon)`; histogram scale is
`2 / histogram epsilon` for every bin, including empty bins. Negative protected
counts are clamped to zero; percentile interpolation uses each bin's actual width.
The exact personal score is still supplied through authenticated account access.

## Run the workflow

Stop the old backend before rebuilding. Keep PostgreSQL running. Commands prompt
for the database password if DB_PASSWORD is unset, and for an operator name on
mutations. Source credentials use the existing SOURCE_DB_* overrides.

First, explicitly persist the policy:

```powershell
.\release.ps1 -Action initialise-policy
.\release.ps1 -Action status
```

For a database with existing saved summaries, account for them without resampling:

```powershell
.\release.ps1 -Action adopt-legacy
.\release.ps1 -Action status
```

Adoption charges every existing unaccounted mean and any associated histogram,
including older demo versions. It preserves their values and saves draft ledger
entries. If their total exceeds the ceiling, the entire adoption rolls back.
It refuses mismatched measurement/bounds so old data is not silently relabelled.
A legacy mean without a histogram is charged but cannot be published as a complete
comparison. No histogram is automatically generated for it.

For a fresh source snapshot with no saved summary, explicitly generate a draft:

```powershell
.\release.ps1 -Action generate
.\release.ps1 -Action status
```

Review the status output's ID, measurement, dataset version, settings, and cost.
Use the ID for the currently selected source snapshot, normally `source:dummy-v1`.
Then publish (replace 123 with that ID):

```powershell
.\release.ps1 -Action publish -ReleaseId 123
.\run.ps1
```

For an adopted complete legacy release, publish its ID directly; do not run
generate to replace it. Until a complete release is explicitly published, the
comparison API returns 503 and the page says the comparison is not available yet.
Authentication remains available. The commands do not expose draft statistics.

## What the code does

1. `MeasurementDefinition` validates configuration; `ReleaseConfiguration` binds
   it with `DemoBudgetSettings` from the demo properties.
2. `release.ps1` starts the application without a web server. `ReleaseCommandRunner`
   dispatches the selected operation to `ReleaseService`.
3. `ReleaseService.generate` locks the shared `privacy_budget` row, checks that
   saved summaries are accounted for and verifies the source snapshot. It reserves
   cost, calls `DifferentialPrivacy`, and saves results and a `privacy_release`
   draft in one database transaction. Failure rolls back the whole transaction.
4. `PrivacyBudget` stores the fixed ceiling, spent amount, initial historical
   charge, and initialisation metadata. Decimal arithmetic avoids rounding drift
   in budget addition. The repository uses a database write lock to serialize
   competing release commands across application instances.
5. `PrivacyRelease` links one charge to one saved summary and stores frozen
   measurement settings, label, units, generation actor/time, and publication
   actor/time. Publication only changes its publication metadata.
6. `PopulationHistogramEntity` saves explicit edges with noisy counts. Old rows
   without edges retain their original equal-width interpretation.
7. `PopulationSummaryService` only reads published releases. It verifies source
   fingerprints and computes a participant's difference/approximate percentile
   from saved statistics. `ComparisonController` supplies frozen units and label
   to the minimal frontend.

The former startup initializer was removed. Existing saved values are not deleted
or regenerated. New tables are `privacy_budget` and `privacy_release`; the existing
histogram table gains nullable `bin_boundaries`. Explicit Flyway migrations now manage these changes; normal startup validates the schema. See [operations and migration instructions](OPERATIONS.md).

Generation is idempotent for the same snapshot and settings: retries reuse the
saved release without another charge or draw. Settings are frozen, so changing
configuration does not reinterpret a published histogram. Generating again with
changed settings for the same snapshot is rejected. A genuinely new immutable
snapshot/version requires a new charge. Source mutation under an existing version
is rejected, including at publication.

Drafts remain charged even if never published. Publishing and repeated viewing
cost nothing further. There is no delete, refund, cap-increase, or budget-reset
command. Editing configuration cannot raise a persisted ceiling; reinitialising
with different policy settings fails. Missing ledger entries cause subsequent
mutating operations to fail rather than silently recover budget.

## Tests and remaining decisions

`ReleaseWorkflowTests` covers no startup generation, draft visibility, publication,
retry reuse, exhaustion, rollback, legacy adoption, source mutation, missing ledger
records, simultaneous retries, and competing versions sharing the last allowance.
`MeasurementDefinitionTests` covers invalid boundaries and unequal-bin percentile
interpolation. Existing source/account integration tests explicitly generate and
publish their own test release. The default tests use temporary H2 databases. The separate PostgreSQL runner tests migrations and concurrency against an isolated real PostgreSQL instance; see [operations](OPERATIONS.md). Deployment-specific checks still remain.

The ledger currently adds costs conservatively across all snapshots and measurements
in this application database. It does not implement separate population budgets,
parallel composition, longitudinal contribution limits, or advanced accounting.
The PI/privacy reviewer must approve the protected unit, adjacency, populations,
contribution limits, bounds, bins, total budget and release schedule before those
rules are finalised. The synthetic-source restriction remains enabled.

The Laplace sampler remains an educational floating-point implementation, not a
vetted production DP library. Operator names are local audit labels, not verified
administrator identities. Privileged database edits or restoring an old backup can
defeat the ledger; production needs access separation, durable audit/history and
recovery procedures that preserve privacy expenditure. This change does not certify
the system for real participant data.

For troubleshooting before startup, run `release.ps1 -Action diagnose`. It never generates or publishes a release.
