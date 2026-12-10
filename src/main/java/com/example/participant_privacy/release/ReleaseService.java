package com.example.participant_privacy.release;

import com.example.participant_privacy.privacy.*;
import com.example.participant_privacy.source.*;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Administrator operations. A DB row lock serializes generation/adoption/publication across instances. */
@Service
@Profile("source-demo")
public class ReleaseService {
    private final PrivacyBudgetRepository budgets;
    private final PrivacyReleaseRepository releases;
    private final PopulationSummaryRepository summaries;
    private final PopulationHistogramRepository histograms;
    private final PopulationSource source;
    private final DifferentialPrivacy privacy;
    private final MeasurementSettings measurementSettings;
    private final DemoBudgetSettings settings;

    public ReleaseService(PrivacyBudgetRepository budgets, PrivacyReleaseRepository releases,
            PopulationSummaryRepository summaries, PopulationHistogramRepository histograms,
            PopulationSource source, DifferentialPrivacy privacy, MeasurementSettings measurementSettings, DemoBudgetSettings settings) {
        this.budgets = budgets; this.releases = releases; this.summaries = summaries; this.histograms = histograms;
        this.source = source; this.privacy = privacy; this.measurementSettings = measurementSettings; this.settings = settings;
    }

    @Transactional
    public BudgetStatus initialisePolicy(String actor) {
        return initialisePolicy(actor, settings);
    }

    @Transactional
    public BudgetStatus initialisePolicy(String actor, DemoBudgetSettings requested) {
        actor(actor);
        if (!budgets.existsById(1L)) {
            if (releases.count() != 0) throw new IllegalStateException("Ledger exists without policy. Restore the policy; do not reset it.");
            // Concurrent first initialisation can fail the unique PK; retry reuses the existing policy.
            budgets.saveAndFlush(new PrivacyBudget(requested, actor));
        }
        PrivacyBudget budget = lock();
        if (budget.getTotalEpsilon().compareTo(requested.totalEpsilon()) != 0
                || budget.getHistoricalEpsilon().compareTo(requested.historicalEpsilon()) != 0) {
            throw new IllegalStateException("Policy already exists with different limits. Configuration cannot reset/increase it.");
        }
        return statusOf(budget);
    }

    @Transactional
    public Long generate(String actor) { return generate(actor, null, null); }

    @Transactional
    public Long generate(String actor, String expectedVersion, String expectedDefinition) {
        return generateFor(measurementSettings.defaultId(),actor,expectedVersion,expectedDefinition);
    }
    @Transactional
    public Long generateFor(String measurement,String actor,String expectedVersion,String expectedDefinition) {
        return generateFor(measurement,actor,expectedVersion,expectedDefinition,null);
    }
    @Transactional
    public Long generateFor(String measurement,String actor,String expectedVersion,String expectedDefinition,String expectedFingerprint) {
        actor(actor);
        PrivacyBudget budget = lock();
        MeasurementDefinition definition = measurementSettings.current(measurement);
        assertAccounted();
        PopulationSnapshot snapshot = loadMeasurement(measurement);
        if ((expectedFingerprint != null && !expectedFingerprint.equals(snapshot.fingerprint()))
                || (expectedVersion != null && !expectedVersion.equals(snapshot.version()))
                || (expectedDefinition != null && !expectedDefinition.equals(definition.signature())))
            throw new IllegalStateException("Release configuration changed. Refresh and review before generating.");
        if (!definition.id().equals(snapshot.measurement())) throw new IllegalStateException("Measurement does not match configuration.");
        var existing = summaries.findByMeasurementAndDatasetVersion(snapshot.measurement(), snapshot.version());
        if (existing.isPresent()) {
            PopulationSummaryEntity summary = existing.get();
            verifySnapshot(summary, snapshot);
            PrivacyRelease release = releases.findById(summary.getId()).orElseThrow();
            if (!definition.signature().equals(release.getDefinition())) {
                throw new IllegalStateException("This snapshot already has a release with other/legacy settings. No replacement was generated.");
            }
            if (summary.includesPercentile() && !histograms.existsById(summary.getId())) throw new IllegalStateException("Saved release is incomplete. Restore it; do not resample.");
            return summary.getId();
        }
        budget.charge(definition.cost()); // Fail BEFORE noise; persisted atomically with results and ledger below.
        Double mean = definition.includesMean() ? privacy.privateMean(snapshot.values(), definition.lowerBound(), definition.upperBound(), definition.meanEpsilon().doubleValue()) : null;
        ProtectedHistogram histogram = definition.includesPercentile() ? privacy.privateHistogram(snapshot.values(), definition.binBoundaries(), definition.histogramEpsilon().doubleValue()) : null;
        PopulationSummaryEntity summary = new PopulationSummaryEntity(snapshot.measurement(), snapshot.version(),
                mean, definition.lowerBound(), definition.upperBound(), definition.meanEpsilon().doubleValue(), snapshot.values().size(), snapshot.fingerprint());
        summary.freezeSettings(definition);
        summary = summaries.saveAndFlush(summary);
        if(histogram!=null) histograms.save(new PopulationHistogramEntity(summary, histogram, definition.histogramEpsilon().doubleValue()));
        releases.save(new PrivacyRelease(summary, definition.cost(), definition.signature(), definition.label(), definition.units(), actor, false));
        return summary.getId();
    }

    @Transactional
    public void publish(Long summaryId, String actor) {
        actor(actor);
        lock(); assertAccounted();
        PrivacyRelease release = releases.findById(summaryId).orElseThrow(() -> new IllegalStateException("Unknown release."));
        PopulationSummaryEntity summary = summaries.findById(summaryId).orElseThrow();
        if (summary.includesPercentile() && !histograms.existsById(summaryId)) throw new IllegalStateException("No saved histogram; cannot publish a comparison.");
        PopulationSnapshot snapshot = loadMeasurement(summary.getMeasurement());
        if (!summary.getMeasurement().equals(snapshot.measurement()) || !summary.getDatasetVersion().equals(snapshot.version())) {
            throw new IllegalStateException("Select this release's source snapshot before publishing.");
        }
        verifySnapshot(summary, snapshot);
        release.publish(actor); // No additional charge and no new noise, including retries.
    }

    /** Inspection exposes frozen metadata only, never draft numerical results. */
    @Transactional(readOnly=true)
    public SavedDraft inspectSaved(Long id) {
        var release=releases.findById(id).orElseThrow(()->new IllegalArgumentException("Release not found. Refresh saved drafts."));
        var summary=summaries.findById(id).orElseThrow();
        var histogram=histograms.findById(id).orElse(null);
        if(summary.includesMean() && summary.getProtectedMean()==null || summary.includesPercentile() && histogram==null)
            throw new IllegalStateException("Saved statistics are incomplete. Restore the release; do not regenerate it.");
        var boundaries=summary.getConfiguredBoundaries()!=null?summary.getConfiguredBoundaries():histogram==null?List.of(summary.getLowerBound(),summary.getUpperBound()):histogram.histogram().boundaries();
        return new SavedDraft(id,summary.getMeasurement(),release.getLabel(),release.getUnits(),summary.getDatasetVersion(),summary.getStatistics().name(),
                summary.getLowerBound(),summary.getUpperBound(),boundaries,summary.includesMean()?summary.getEpsilon():null,
                summary.includesPercentile()?histogram.getEpsilon():null,release.getCost(),release.isPublished()?"PUBLISHED":"DRAFT",
                release.getGeneratedBy(),release.getGeneratedAt(),measurementSettings.visible(summary.getMeasurement()));
    }

    /** Publish an explicitly chosen saved release without changing preparation selection. */
    @Transactional
    public void publishSaved(Long id,String actor) {
        actor(actor);lock();assertAccounted();
        var release=releases.findById(id).orElseThrow(()->new IllegalArgumentException("Release not found. Refresh saved drafts."));
        if(release.isPublished()) return; // A lost-response retry must not change publication order.
        inspectSaved(id);
        var summary=summaries.findById(id).orElseThrow();
        PopulationSnapshot snapshot;
        try { snapshot=source.loadVersion(summary.getDatasetVersion()); }
        catch(IllegalArgumentException | IllegalStateException ex) { throw new IllegalStateException("The draft's source snapshot is unavailable. Restore that snapshot before publishing."); }
        if(!summary.getMeasurement().equals(snapshot.measurement()) || !summary.getDatasetVersion().equals(snapshot.version()))
            throw new IllegalStateException("The source does not match this draft. Restore the original snapshot.");
        verifySnapshot(summary,snapshot);
        release.publish(actor);
    }
    public record SavedDraft(Long id,String measurement,String label,String units,String datasetVersion,String statistics,
            double lowerBound,double upperBound,List<Double> binBoundaries,Double meanEpsilon,Double histogramEpsilon,
            BigDecimal cost,String state,String generatedBy,java.time.Instant generatedAt,boolean visible) {}

    /** Explicitly records ALL existing rows, including the old five-person mean, without new noise. */
    @Transactional
    public BudgetStatus adoptLegacy(String actor) {
        actor(actor);
        PrivacyBudget budget = lock();
        MeasurementDefinition definition = measurementSettings.current();
        for (PopulationSummaryEntity summary : summaries.findAll()) {
            if (releases.existsById(summary.getId())) continue;
            if (!definition.id().equals(summary.getMeasurement()) || summary.getLowerBound() != definition.lowerBound()
                    || summary.getUpperBound() != definition.upperBound()) {
                throw new IllegalStateException("Legacy measurement/bounds differ. Review metadata before adoption.");
            }
            BigDecimal cost = BigDecimal.valueOf(summary.getEpsilon());
            var histogram = histograms.findById(summary.getId());
            if (histogram.isPresent()) cost = cost.add(BigDecimal.valueOf(histogram.get().getEpsilon()));
            MeasurementDefinition.validateEpsilon(cost);
            budget.charge(cost);
            releases.save(new PrivacyRelease(summary, cost, "legacy: saved settings; previously exposed",
                    definition.label(), definition.units(), actor, true));
        }
        return statusOf(budget);
    }

    @Transactional(readOnly = true)
    public BudgetStatus status() {
        return statusOf(budgets.findById(1L).orElseThrow(() -> new IllegalStateException("Initialise the demo policy first.")));
    }

    public PopulationSnapshot loadMeasurement(String measurement) {
        return measurementSettings.defaultId().equals(measurement)?source.load():source.loadMeasurement(measurement);
    }
    @Transactional public PrivacyBudget lockForWorkflow() { var budget=lock();assertAccounted();return budget; }
    private PrivacyBudget lock() {
        PrivacyBudget budget = budgets.lockBudget().orElseThrow(() -> new IllegalStateException("Initialise the demo policy first."));
        BigDecimal recorded = releases.findAll().stream().map(PrivacyRelease::getCost)
                .reduce(budget.getHistoricalEpsilon(), BigDecimal::add);
        if (recorded.compareTo(budget.getSpentEpsilon()) != 0) throw new IllegalStateException("Budget/ledger mismatch. Restore records; generation is blocked.");
        return budget;
    }
    private void assertAccounted() {
        if (summaries.findAll().stream().anyMatch(summary -> !releases.existsById(summary.getId()))) {
            throw new IllegalStateException("Unaccounted existing summaries. Run adopt-legacy before generating/publishing.");
        }
    }
    private BudgetStatus statusOf(PrivacyBudget budget) {
        List<ReleaseStatus> rows = releases.findAll().stream().map(release -> new ReleaseStatus(release.getSummaryId(),
                release.getMeasurement(), release.getDatasetVersion(),
                release.isPublished() ? "PUBLISHED" : "DRAFT", release.getCost(), release.isLegacy(), release.getDefinition(), release.getGeneratedBy(), release.getGeneratedAt(), release.getPublishedBy(), release.getPublishedAt())).toList();
        long unaccounted = summaries.findAll().stream().filter(summary -> !releases.existsById(summary.getId())).count();
        return new BudgetStatus("ILLUSTRATIVE DEMO POLICY â€” not approved for real data", budget.getTotalEpsilon(), budget.getSpentEpsilon(),
                budget.getTotalEpsilon().subtract(budget.getSpentEpsilon()), unaccounted, rows);
    }
    public static void verifySnapshot(PopulationSummaryEntity summary, PopulationSnapshot snapshot) {
        if (!snapshot.fingerprint().equals(summary.getSourceFingerprint())) throw new ResponseStatusException(HttpStatus.CONFLICT, "Source snapshot changed.");
    }
    private static void actor(String actor) {
        if (actor == null || actor.isBlank() || actor.length() > 120) throw new IllegalArgumentException("Operator name required (max 120 characters).");
    }
    public record ReleaseStatus(Long id, String measurement, String datasetVersion, String state,
            BigDecimal cost, boolean legacy, String settings, String generatedBy, java.time.Instant generatedAt,
            String publishedBy, java.time.Instant publishedAt) {}
    public record BudgetStatus(String policy, BigDecimal total, BigDecimal spent, BigDecimal remaining,
            long unaccountedSummaries, List<ReleaseStatus> releases) {}
}
