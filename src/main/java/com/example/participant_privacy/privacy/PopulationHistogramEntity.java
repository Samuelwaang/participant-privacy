package com.example.participant_privacy.privacy;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.Arrays;
import java.util.stream.Collectors;

/** Separate release preserves existing mean rows when histogram support is first enabled. */
@Entity
@Table(name = "population_histogram")
public class PopulationHistogramEntity {
    @Id private Long summaryId;
    @MapsId @OneToOne(optional = false) @JoinColumn(name = "summary_id", updatable = false)
    private PopulationSummaryEntity summary;
    @Column(nullable = false, updatable = false) private double epsilon;
    @Column(nullable = false, updatable = false) private double lowerBound;
    @Column(nullable = false, updatable = false) private double upperBound;
    @Column(nullable = false, updatable = false) private Instant createdAt;
    @Column(nullable = false, updatable = false, length = 4000) private String protectedCounts;
    // Nullable only for pre-configuration rows; those had equally spaced bins.
    @Column(updatable = false, length = 4000) private String binBoundaries;

    protected PopulationHistogramEntity() {}
    public PopulationHistogramEntity(PopulationSummaryEntity summary, ProtectedHistogram histogram, double epsilon) {
        this.summary = summary;
        this.epsilon = epsilon;
        lowerBound = histogram.lowerBound();
        upperBound = histogram.upperBound();
        createdAt = Instant.now();
        protectedCounts = histogram.counts().stream().map(String::valueOf).collect(Collectors.joining(","));
        binBoundaries = histogram.boundaries().stream().map(String::valueOf).collect(Collectors.joining(","));
    }
    public double getEpsilon() { return epsilon; }
    public ProtectedHistogram histogram() {
        if (binBoundaries != null) return new ProtectedHistogram(
                Arrays.stream(binBoundaries.split(",")).map(Double::valueOf).toList(),
                Arrays.stream(protectedCounts.split(",")).map(Double::valueOf).toList());
        return new ProtectedHistogram(lowerBound, upperBound,
                Arrays.stream(protectedCounts.split(",")).map(Double::valueOf).toList());
    }
}
