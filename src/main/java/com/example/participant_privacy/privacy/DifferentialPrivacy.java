package com.example.participant_privacy.privacy;

import org.apache.commons.math3.distribution.LaplaceDistribution;
import org.apache.commons.math3.random.RandomGeneratorFactory;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.List;
import java.util.Objects;
import java.util.function.DoubleUnaryOperator;

@Service
public class DifferentialPrivacy {

    private final DoubleUnaryOperator sampleNoise;

    public DifferentialPrivacy() {
        this(new SecureRandom());
    }

    // Reuse one automatically seeded cryptographic generator for this service.
    // Apache's adapter delegates draws to SecureRandom; it does not replace it.
    DifferentialPrivacy(SecureRandom random) {
        var generator = RandomGeneratorFactory.createRandomGenerator(Objects.requireNonNull(random));
        this.sampleNoise = scale -> new LaplaceDistribution(generator, 0.0, scale).sample();
    }

    // Test seam: predictable noise belongs in tests, not in application wiring.
    DifferentialPrivacy(DoubleUnaryOperator sampleNoise) {
        this.sampleNoise = Objects.requireNonNull(sampleNoise);
    }

    public double privateMean(List<Double> values, double lowerBound,
            double upperBound, double epsilon) {
        if (values == null || values.isEmpty()) {
            throw new IllegalArgumentException("At least one measurement is required.");
        }
        if (!Double.isFinite(lowerBound) || !Double.isFinite(upperBound)
                || lowerBound >= upperBound
                || !Double.isFinite(upperBound - lowerBound)) {
            throw new IllegalArgumentException("Bounds must be finite with a positive finite range.");
        }
        if (!Double.isFinite(epsilon) || epsilon <= 0) {
            throw new IllegalArgumentException("Epsilon must be finite and greater than zero.");
        }

        double scale = ((upperBound - lowerBound) / values.size()) / epsilon;
        if (!Double.isFinite(scale) || scale <= 0) {
            throw new IllegalArgumentException("Parameters produce an unrepresentable noise scale.");
        }

        double mean = 0.0;
        for (Double value : values) {
            if (value == null || !Double.isFinite(value)) {
                throw new IllegalArgumentException("Every participant must have one finite measurement.");
            }
            double clipped = Math.max(lowerBound, Math.min(upperBound, value));
            mean += clipped / values.size();
        }

        double noisyMean = mean + sampleNoise.applyAsDouble(scale);
        return Math.max(lowerBound, Math.min(upperBound, noisyMean));
    }

    public ProtectedHistogram privateHistogram(List<Double> values, double lowerBound,
            double upperBound, int binCount, double epsilon) {
        return privateHistogram(values, ProtectedHistogram.equalBoundaries(lowerBound, upperBound, binCount), epsilon);
    }

    public ProtectedHistogram privateHistogram(List<Double> values, List<Double> boundaries, double epsilon) {
        ProtectedHistogram.validateBoundaries(boundaries);
        double lowerBound = boundaries.get(0);
        double upperBound = boundaries.get(boundaries.size() - 1);
        int binCount = boundaries.size() - 1;
        if (values == null || values.isEmpty() || binCount < 1 || binCount > 100
                || !Double.isFinite(lowerBound) || !Double.isFinite(upperBound)
                || lowerBound >= upperBound || !Double.isFinite(upperBound - lowerBound)
                || !Double.isFinite(epsilon) || epsilon <= 0) {
            throw new IllegalArgumentException("Invalid histogram parameters.");
        }
        // Replace-one adjacency moves a contribution between two bins: vector L1 sensitivity is 2.
        double scale = 2.0 / epsilon;
        if (!Double.isFinite(scale) || scale <= 0) throw new IllegalArgumentException("Invalid noise scale.");
        double[] counts = new double[binCount];
        for (Double value : values) {
            if (value == null || !Double.isFinite(value)) throw new IllegalArgumentException("Invalid measurement.");
            double clipped = Math.max(lowerBound, Math.min(upperBound, value));
            int bin = ProtectedHistogram.binFor(clipped, boundaries);
            counts[bin]++;
        }
        // Include empty bins; all boundaries are public, fixed before looking at the data.
        for (int i = 0; i < counts.length; i++) counts[i] = Math.max(0, counts[i] + sampleNoise.applyAsDouble(scale));
        return new ProtectedHistogram(boundaries, java.util.Arrays.stream(counts).boxed().toList());
    }
}
