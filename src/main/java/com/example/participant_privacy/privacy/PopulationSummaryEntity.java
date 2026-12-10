package com.example.participant_privacy.privacy;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "demo_population_summary", uniqueConstraints = @UniqueConstraint(
        columnNames = {"measurement", "dataset_version"}))
public class PopulationSummaryEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, updatable = false)
    private String measurement;
    @Column(name = "dataset_version", nullable = false, updatable = false)
    private String datasetVersion;
    @Column(updatable = false)
    private Double protectedMean;
    @Column(nullable = false, updatable = false)
    private double lowerBound;
    @Column(nullable = false, updatable = false)
    private double upperBound;
    @Column(nullable = false, updatable = false)
    private double epsilon;
    @Column(nullable = false, updatable = false)
    private int populationSize;
    @Column(nullable = false, updatable = false)
    private Instant createdAt;
    // Internal integrity metadata. Nullable to preserve existing database rows.
    @Column(length = 64, updatable = false)
    private String sourceFingerprint;

    @Enumerated(EnumType.STRING) @Column(nullable=false,updatable=false,length=16)
    private com.example.participant_privacy.release.MeasurementDefinition.Statistics statistics=com.example.participant_privacy.release.MeasurementDefinition.Statistics.BOTH;
    @Column(updatable=false,length=4000) private String configuredBoundaries;
    @Column(updatable=false) private Double configuredHistogramEpsilon;
    public void freezeSettings(com.example.participant_privacy.release.MeasurementDefinition definition) {
        if(id!=null) throw new IllegalStateException("Saved release settings are immutable.");
        statistics=definition.statistics();configuredBoundaries=definition.binBoundaries().stream().map(Object::toString).collect(java.util.stream.Collectors.joining(","));
        configuredHistogramEpsilon=definition.histogramEpsilon().doubleValue();
    }
    public com.example.participant_privacy.release.MeasurementDefinition.Statistics getStatistics() { return statistics; }
    public boolean includesMean() { return statistics!=com.example.participant_privacy.release.MeasurementDefinition.Statistics.PERCENTILE; }
    public boolean includesPercentile() { return statistics!=com.example.participant_privacy.release.MeasurementDefinition.Statistics.MEAN; }
    public java.util.List<Double> getConfiguredBoundaries() { return configuredBoundaries==null?null:java.util.Arrays.stream(configuredBoundaries.split(",")).map(Double::valueOf).toList(); }
    public Double getConfiguredHistogramEpsilon() { return configuredHistogramEpsilon; }

    protected PopulationSummaryEntity() {}

    public PopulationSummaryEntity(String measurement,String datasetVersion,double mean,double lower,double upper,double epsilon,int count,String fingerprint) {
        this(measurement,datasetVersion,Double.valueOf(mean),lower,upper,epsilon,count,fingerprint);
    }

    public PopulationSummaryEntity(String measurement, String datasetVersion,
            Double protectedMean, double lowerBound, double upperBound,
            double epsilon, int populationSize, String sourceFingerprint) {
        this.measurement = measurement;
        this.datasetVersion = datasetVersion;
        this.protectedMean = protectedMean;
        this.lowerBound = lowerBound;
        this.upperBound = upperBound;
        this.epsilon = epsilon;
        this.populationSize = populationSize;
        this.createdAt = Instant.now();
        this.sourceFingerprint = sourceFingerprint;
    }

    public Long getId() { return id; }

    public String getSourceFingerprint() { return sourceFingerprint; }
    public String getMeasurement() { return measurement; }
    public String getDatasetVersion() { return datasetVersion; }
    public Double getProtectedMean() { return protectedMean; }
    public double getLowerBound() { return lowerBound; }
    public double getUpperBound() { return upperBound; }
    public double getEpsilon() { return epsilon; }
    public int getPopulationSize() { return populationSize; }
    public Instant getCreatedAt() { return createdAt; }
}
