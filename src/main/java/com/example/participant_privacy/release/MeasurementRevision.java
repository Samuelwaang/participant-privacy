package com.example.participant_privacy.release;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.stream.Collectors;

/** An immutable settings revision. Saved releases retain their own settings. */
@Entity
@Table(name="measurement_revision")
public class MeasurementRevision {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(nullable=false,length=64) private String measurement;
    @Column(nullable=false,length=120) private String label;
    @Column(nullable=false,length=64) private String units;
    @Column(nullable=false) private double lowerBound;
    @Column(nullable=false) private double upperBound;
    @Column(nullable=false,length=4000) private String boundaries;
    @Column(nullable=false,precision=19,scale=6) private BigDecimal meanEpsilon;
    @Column(nullable=false,precision=19,scale=6) private BigDecimal histogramEpsilon;
    @Column(nullable=false,length=120) private String editedBy;
    @Column(nullable=false) private Instant editedAt;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=16) private MeasurementDefinition.Statistics statistics=MeasurementDefinition.Statistics.BOTH;
    protected MeasurementRevision() {}
    public MeasurementRevision(MeasurementDefinition d,String actor) {
        statistics=d.statistics();measurement=d.id();label=d.label();units=d.units();lowerBound=d.lowerBound();upperBound=d.upperBound();
        boundaries=d.binBoundaries().stream().map(Object::toString).collect(Collectors.joining(","));
        if(boundaries.length()>4000 || d.signature().length()>4000) throw new IllegalArgumentException("Too many histogram boundaries.");
        meanEpsilon=d.meanEpsilon();histogramEpsilon=d.histogramEpsilon();editedBy=actor;editedAt=Instant.now();
    }
    public MeasurementDefinition definition() {
        return new MeasurementDefinition(measurement,label,units,lowerBound,upperBound,
                Arrays.stream(boundaries.split(",")).map(Double::valueOf).toList(),meanEpsilon,histogramEpsilon,statistics);
    }
    public Long getId() { return id; }
    public String getEditedBy() { return editedBy; }
    public Instant getEditedAt() { return editedAt; }
}
