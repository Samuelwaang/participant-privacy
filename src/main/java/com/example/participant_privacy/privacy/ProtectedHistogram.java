package com.example.participant_privacy.privacy;

import java.util.List;
import java.util.stream.IntStream;

/** Protected counts with their frozen public bin boundaries. */
public record ProtectedHistogram(List<Double> boundaries, List<Double> counts) {
    public ProtectedHistogram {
        validateBoundaries(boundaries);
        boundaries = List.copyOf(boundaries);
        if (counts == null || counts.size() != boundaries.size() - 1) throw new IllegalArgumentException("Count/bin mismatch.");
        for (Double count : counts) {
            if (count == null || !Double.isFinite(count) || count < 0) throw new IllegalArgumentException("Invalid protected count.");
        }
        counts = List.copyOf(counts);
        if (!Double.isFinite(counts.stream().mapToDouble(Double::doubleValue).sum())) throw new IllegalArgumentException("Invalid total.");
    }
    // Compatibility with saved legacy histograms, which used equally spaced bins.
    public ProtectedHistogram(double lowerBound, double upperBound, List<Double> counts) {
        this(equalBoundaries(lowerBound, upperBound, counts == null ? 0 : counts.size()), counts);
    }
    public double lowerBound() { return boundaries.get(0); }
    public double upperBound() { return boundaries.get(boundaries.size() - 1); }

    public static List<Double> equalBoundaries(double lower, double upper, int bins) {
        if (bins < 1 || bins > 100) throw new IllegalArgumentException("Use 1-100 bins.");
        return IntStream.rangeClosed(0, bins).mapToObj(i -> i == bins ? upper : lower + (upper - lower) * ((double) i / bins)).toList();
    }
    public static void validateBoundaries(List<Double> edges) {
        if (edges == null || edges.size() < 2 || edges.size() > 101) throw new IllegalArgumentException("Use 2-101 boundaries.");
        for (int i = 0; i < edges.size(); i++) {
            if (edges.get(i) == null || !Double.isFinite(edges.get(i))
                    || (i > 0 && edges.get(i) <= edges.get(i - 1))) throw new IllegalArgumentException("Boundaries must be finite and strictly increasing.");
        }
        if (!Double.isFinite(edges.get(edges.size() - 1) - edges.get(0))) throw new IllegalArgumentException("Invalid range.");
    }
    public static int binFor(double value, List<Double> edges) {
        int bin = 0;
        while (bin < edges.size() - 2 && value >= edges.get(bin + 1)) bin++;
        return bin;
    }
    /** Null means no noisy mass remained; never resample just to force an answer. */
    public Double percentile(double score) {
        if (!Double.isFinite(score)) throw new IllegalArgumentException("Invalid score.");
        double total = counts.stream().mapToDouble(Double::doubleValue).sum();
        if (total == 0) return null;
        double clipped = Math.max(lowerBound(), Math.min(upperBound(), score));
        int bin = binFor(clipped, boundaries);
        double fraction = (clipped - boundaries.get(bin)) / (boundaries.get(bin + 1) - boundaries.get(bin));
        double below = 0;
        for (int i = 0; i < bin; i++) below += counts.get(i);
        below += counts.get(bin) * fraction;
        return Math.max(0, Math.min(100, 100 * (below / total)));
    }
}
