package com.example.participant_privacy.comparison;

import com.example.participant_privacy.privacy.PopulationSummaryEntity;
import com.example.participant_privacy.privacy.PopulationSummaryService;
import com.example.participant_privacy.auth.AccountPrincipal;
import com.example.participant_privacy.auth.AccountService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import java.time.Instant;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Participant selection comes from the authenticated account, never a request parameter. */
@RestController
@Profile("source-demo")
public class ComparisonController {
    private final PopulationSummaryService summaries;
    private final AccountService accounts;
    private final com.example.participant_privacy.release.MeasurementSettings settings;
    private final com.example.participant_privacy.release.PrivacyReleaseRepository releases;

    public ComparisonController(PopulationSummaryService summaries, AccountService accounts, com.example.participant_privacy.release.MeasurementSettings settings, com.example.participant_privacy.release.PrivacyReleaseRepository releases) {
        this.summaries = summaries;
        this.accounts = accounts;this.settings=settings;this.releases=releases;
    }

    @GetMapping("/api/comparison/me")
    public ResponseEntity<ComparisonResponse> comparison(@AuthenticationPrincipal AccountPrincipal principal, @org.springframework.web.bind.annotation.RequestParam(required=false) String measurement) {
        var comparison = summaries.readComparison(accounts.participantId(principal),measurement==null?settings.defaultId():measurement);
        PopulationSummaryEntity summary = comparison.summary();
        double participantScore = comparison.participantScore();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(
                new ComparisonResponse(true, principal.getUsername(), participantScore,
                        summary.getProtectedMean(), summary.getProtectedMean()==null?null:participantScore - summary.getProtectedMean(),
                        summary.getId(), summary.getDatasetVersion(), summary.getCreatedAt(),
                        summary.getLowerBound(), summary.getUpperBound(), summary.getPopulationSize(),
                        comparison.approximatePercentile(), comparison.histogramEpsilon(), comparison.combinedEpsilon(),
                        comparison.units(), comparison.measurementLabel(), summary.getStatistics().name()));
    }

    @GetMapping("/api/comparison/measurements")
    public ResponseEntity<java.util.List<MeasurementChoice>> measurements(@AuthenticationPrincipal AccountPrincipal principal) {
        accounts.participantId(principal);
        var choices=settings.all().stream().filter(d->settings.visible(d.id())).map(d->{
            var published=releases.findFirstBySummaryMeasurementAndPublishedAtIsNotNullOrderByPublishedAtDescSummaryIdDesc(d.id());
            return new MeasurementChoice(d.id(),published.map(r->r.getLabel()).orElse(d.label()),published.isPresent());
        }).toList();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(choices);
    }
    public record MeasurementChoice(String id,String label,boolean published) {}

    public record ComparisonResponse(boolean simulated, String participantLabel,
            double participantScore, Double protectedPopulationMean, Double difference,
            Long summaryId, String datasetVersion, Instant createdAt,
            double lowerBound, double upperBound, int populationSize,
            Double approximatePercentile, double histogramEpsilon, double combinedEpsilon,
            String units, String measurementLabel, String statistics) {}
}
