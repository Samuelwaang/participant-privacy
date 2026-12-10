package com.example.participant_privacy.privacy;

import com.example.participant_privacy.source.PopulationSource;
import com.example.participant_privacy.source.PopulationSnapshot;
import com.example.participant_privacy.release.PrivacyReleaseRepository;
import com.example.participant_privacy.release.PrivacyRelease;
import com.example.participant_privacy.release.ReleaseService;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Participant reads never create releases or spend budget. */
@Service
@Profile("source-demo")
public class PopulationSummaryService {
    private final PopulationSummaryRepository repository;
    private final PopulationSource source;
    private final PopulationHistogramRepository histograms;
    private final PrivacyReleaseRepository releases;
    private final com.example.participant_privacy.release.MeasurementSettings settings;

    public PopulationSummaryService(PopulationSummaryRepository repository, PopulationSource source,
            PopulationHistogramRepository histograms, PrivacyReleaseRepository releases, com.example.participant_privacy.release.MeasurementSettings settings) {
        this.repository = repository; this.source = source; this.histograms = histograms; this.releases = releases; this.settings=settings;
    }
    @Transactional(readOnly = true)
    public PopulationSummaryEntity readSummary() {
        var summary=publishedSummary(settings.defaultId());
        ReleaseService.verifySnapshot(summary,publishedSource(summary.getDatasetVersion()));
        return summary;
    }

    @Transactional(readOnly = true)
    public SavedComparison readComparison(String participantId) { return readComparison(participantId,settings.defaultId()); }
    @Transactional(readOnly=true)
    public SavedComparison readComparison(String participantId,String measurement) {
        try { if(!settings.visible(measurement)) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Measurement is not available."); }
        catch(IllegalArgumentException ex) { throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Measurement is not available."); }
        PopulationSummaryEntity summary = publishedSummary(measurement);
        PopulationSnapshot snapshot = publishedSource(summary.getDatasetVersion());
        ReleaseService.verifySnapshot(summary,snapshot);
        PrivacyRelease release = releases.findById(summary.getId()).orElseThrow();
        double score;
        try { score=snapshot.scoreFor(participantId); }
        catch(IllegalStateException ex) { throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"No comparison for this participant in the published snapshot."); }
        PopulationHistogramEntity histogram = summary.includesPercentile() ? histograms.findById(summary.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Comparison unavailable.")) : null;
        return new SavedComparison(summary, score, histogram==null?null:histogram.histogram().percentile(score),
                histogram==null?0:histogram.getEpsilon(), release.getCost().doubleValue(), release.getUnits(), release.getLabel());
    }
    private PopulationSnapshot publishedSource(String version) {
        try { return source.loadVersion(version); }
        catch(IllegalStateException | IllegalArgumentException ex) { throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Published source snapshot is unavailable."); }
    }
    private PopulationSummaryEntity publishedSummary(String measurement) {
        var release=releases.findFirstBySummaryMeasurementAndPublishedAtIsNotNullOrderByPublishedAtDescSummaryIdDesc(measurement)
                .orElseThrow(()->new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"No published comparison yet."));
        return repository.findById(release.getSummaryId())
                .orElseThrow(()->new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Published comparison unavailable."));
    }
    public record SavedComparison(PopulationSummaryEntity summary, double participantScore,
            Double approximatePercentile, double histogramEpsilon, double combinedEpsilon, String units, String measurementLabel) {}
}
