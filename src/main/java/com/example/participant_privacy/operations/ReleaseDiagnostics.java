package com.example.participant_privacy.operations;

import java.math.BigDecimal;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import com.example.participant_privacy.source.*;
import com.example.participant_privacy.release.MeasurementDefinition;

/** Read-only administrator diagnostics. Never samples noise, writes records, or prints measurements. */
public final class ReleaseDiagnostics {
    public record Report(String code, List<String> checks, String nextAction) {
        public String format() { return String.join(System.lineSeparator(), checks) + "\nResult: " + code + "\nNext action: " + nextAction; }
    }
    private static Report result(String code, List<String> checks, String action) {
        return new Report(code, List.copyOf(checks), action);
    }
    public static Report inspect(DataSource database, PopulationSource source, MeasurementDefinition definition) {
        var lines = new ArrayList<String>();
        var jdbc = new JdbcTemplate(database);
        try {
            jdbc.queryForObject("SELECT 1", Integer.class);
            lines.add("Application database: Connected");
        } catch (Exception ex) {
            return result("APP_DATABASE_UNAVAILABLE", lines, "Check application database connection settings. Credentials are not shown.");
        }
        try {
            for (String table : List.of("demo_population_summary", "population_histogram", "privacy_budget", "privacy_release"))
                jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
            jdbc.queryForList("SELECT bin_boundaries FROM population_histogram WHERE 1=0");
        } catch (Exception ex) {
            return result("SCHEMA_UNAVAILABLE", lines, "Run the explicit migration workflow; check schema and database permissions.");
        }
        boolean managed;
        try { managed = jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE success=TRUE", Long.class) > 0; }
        catch (Exception ex) { managed = false; }
        lines.add("Migration history: " + (managed ? "Present" : "Not adopted; run migration workflow before normal startup"));
        // Also used by the non-Spring diagnostic command: honor saved admin settings.
        try {
            if (jdbc.queryForObject("SELECT count(*) FROM information_schema.tables WHERE lower(table_schema)='public' AND lower(table_name)='measurement_revision'",Integer.class)>0) {
                var saved=jdbc.query("SELECT * FROM measurement_revision WHERE measurement=? ORDER BY id DESC LIMIT 1",
                        (row,index)->new MeasurementDefinition(row.getString("measurement"),row.getString("label"),row.getString("units"),
                                row.getDouble("lower_bound"),row.getDouble("upper_bound"),
                                Arrays.stream(row.getString("boundaries").split(",")).map(Double::valueOf).toList(),
                                row.getBigDecimal("mean_epsilon"),row.getBigDecimal("histogram_epsilon"),MeasurementDefinition.Statistics.valueOf(row.getString("statistics"))),definition.id());
                if(!saved.isEmpty()) { definition=saved.get(0); lines.add("Measurement settings: Saved administrator revision"); }
            }
        } catch(Exception ex) {
            return result("SETTINGS_UNAVAILABLE",lines,"Review measurement settings and migrations before generating releases.");
        }
        PopulationSnapshot snapshot;
        try { snapshot = source.load(); }
        catch (Exception ex) { return result("SOURCE_UNAVAILABLE_OR_INVALID", lines, "Check source connection, selected snapshot, synthetic flag, measurement and declared count."); }
        lines.add("Source database: Read and validated");
        lines.add("Selected snapshot: " + snapshot.version());
        var policies = jdbc.queryForList("SELECT total_epsilon,spent_epsilon,historical_epsilon FROM privacy_budget WHERE id=1");
        long releaseCount = jdbc.queryForObject("SELECT count(*) FROM privacy_release", Long.class);
        if (policies.isEmpty()) return result(releaseCount == 0 ? "POLICY_MISSING" : "LEDGER_WITHOUT_POLICY", lines,
                releaseCount == 0 ? "Review demo policy and history, then run release.ps1 -Action initialise-policy." : "Restore the missing policy. Do not reset the ledger.");
        var policy = policies.get(0);
        BigDecimal total = (BigDecimal)policy.get("total_epsilon"), spent = (BigDecimal)policy.get("spent_epsilon");
        BigDecimal recorded = jdbc.queryForObject("SELECT COALESCE(sum(cost),0) FROM privacy_release", BigDecimal.class)
                .add((BigDecimal)policy.get("historical_epsilon"));
        lines.add("Budget: spent " + spent + " / " + total + "; remaining " + total.subtract(spent));
        if (recorded.compareTo(spent) != 0 || spent.signum() < 0 || spent.compareTo(total) > 0)
            return result("LEDGER_MISMATCH", lines, "Review and restore consistent ledger records; do not regenerate or reset spending.");
        long unaccounted = jdbc.queryForObject("SELECT count(*) FROM demo_population_summary s LEFT JOIN privacy_release r ON r.summary_id=s.id WHERE r.summary_id IS NULL", Long.class);
        lines.add("Unaccounted summaries: " + unaccounted);
        if (unaccounted > 0) return result("LEGACY_ADOPTION_REQUIRED", lines, "Review historical costs, then run release.ps1 -Action adopt-legacy.");
        var summaries = jdbc.queryForList("SELECT * FROM demo_population_summary WHERE measurement=? AND dataset_version=?", snapshot.measurement(), snapshot.version());
        if (summaries.isEmpty()) {
            boolean enough = total.subtract(spent).compareTo(definition.cost()) >= 0;
            return result(enough ? "RELEASE_MISSING" : "BUDGET_EXHAUSTED", lines, enough
                    ? "Run release.ps1 -Action generate when ready; it will spend " + definition.cost() + "."
                    : "No allowance for a new release. Keep existing published snapshots; do not reset the budget.");
        }
        var summary = summaries.get(0);
        long id = ((Number)summary.get("id")).longValue();
        lines.add("Matching release: " + id);
        if (!snapshot.fingerprint().equals(summary.get("source_fingerprint")))
            return result("SOURCE_CHANGED", lines, "Restore the matching immutable source snapshot or review a new version. Do not overwrite the saved release.");
        if (!"MEAN".equals(summary.get("statistics"))) {
        var histograms = jdbc.queryForList("SELECT protected_counts,bin_boundaries,lower_bound,upper_bound FROM population_histogram WHERE summary_id=?", id);
        if (histograms.isEmpty()) return result("HISTOGRAM_MISSING", lines, "Restore missing records or review an incomplete legacy release; do not silently resample.");
        try {
            var row = histograms.get(0);
            var counts = Arrays.stream(((String)row.get("protected_counts")).split(",")).map(Double::valueOf).toList();
            if (row.get("bin_boundaries") == null)
                new com.example.participant_privacy.privacy.ProtectedHistogram(((Number)row.get("lower_bound")).doubleValue(), ((Number)row.get("upper_bound")).doubleValue(), counts);
            else new com.example.participant_privacy.privacy.ProtectedHistogram(Arrays.stream(((String)row.get("bin_boundaries")).split(",")).map(Double::valueOf).toList(), counts);
        } catch (RuntimeException ex) { return result("HISTOGRAM_INVALID", lines, "Restore or investigate malformed saved statistics; do not regenerate automatically."); }
        lines.add("Histogram: Present and structurally valid");
        } else lines.add("Histogram: Not selected for this release");
        var release = jdbc.queryForMap("SELECT published_at,definition FROM privacy_release WHERE summary_id=?", id);
        if (!definition.signature().equals(release.get("definition"))) lines.add("Settings: Saved settings differ or are legacy; they remain frozen. Generate will not replace this release.");
        boolean published = release.get("published_at") != null;
        lines.add("Publication status: " + (published ? "PUBLISHED" : "DRAFT"));
        return result(published ? "READY" : "DRAFT", lines, published
                ? "Comparison is published. Viewing it spends no additional budget."
                : "Run release.ps1 -Action publish -ReleaseId " + id + ". Publication adds no noise or charge.");
    }
}
