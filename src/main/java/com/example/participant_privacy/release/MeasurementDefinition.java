package com.example.participant_privacy.release;

import java.math.BigDecimal;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import com.example.participant_privacy.privacy.ProtectedHistogram;

/** One active demo measurement. Configuration is frozen into each generated release. */
@ConfigurationProperties("demo.measurement")
public record MeasurementDefinition(String id, String label, String units, double lowerBound,
        double upperBound, List<Double> binBoundaries, BigDecimal meanEpsilon, BigDecimal histogramEpsilon, Statistics statistics) {
    public enum Statistics { MEAN, PERCENTILE, BOTH }
    public MeasurementDefinition(String id,String label,String units,double lowerBound,double upperBound,List<Double> bins,BigDecimal mean,BigDecimal histogram) {
        this(id,label,units,lowerBound,upperBound,bins,mean,histogram,Statistics.BOTH);
    }
    @org.springframework.boot.context.properties.bind.ConstructorBinding
    public MeasurementDefinition {
        if (statistics == null) statistics = Statistics.BOTH;
        if (id == null || id.isBlank() || id.length() > 64 || label == null || label.isBlank()
                || label.length() > 120 || units == null || units.isBlank() || units.length() > 64) {
            throw new IllegalArgumentException("Demo measurement requires id, label and units.");
        }
        ProtectedHistogram.validateBoundaries(binBoundaries);
        binBoundaries = List.copyOf(binBoundaries);
        if (lowerBound != binBoundaries.get(0) || upperBound != binBoundaries.get(binBoundaries.size() - 1)) {
            throw new IllegalArgumentException("Bin boundaries must start/end at the configured bounds.");
        }
        validateEpsilon(meanEpsilon);
        validateEpsilon(histogramEpsilon);
    }
    public static void validateEpsilon(BigDecimal epsilon) {
        if (epsilon == null || epsilon.signum() <= 0 || epsilon.scale() > 6
                || epsilon.compareTo(new BigDecimal("1000000")) > 0) {
            throw new IllegalArgumentException("Epsilon must be positive, at most 1000000, with at most 6 decimal places.");
        }
    }
    public boolean includesMean() { return statistics != Statistics.PERCENTILE; }
    public boolean includesPercentile() { return statistics != Statistics.MEAN; }
    public BigDecimal cost() { return (includesMean()?meanEpsilon:BigDecimal.ZERO).add(includesPercentile()?histogramEpsilon:BigDecimal.ZERO); }
    public String signature() {
        return id + "|" + label + "|" + units + "|" + binBoundaries + "|"
                + meanEpsilon.stripTrailingZeros().toPlainString() + "|" + histogramEpsilon.stripTrailingZeros().toPlainString() + (statistics == Statistics.BOTH ? "" : "|" + statistics);
    }
}
