package com.example.participant_privacy.privacy;

import java.util.List;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProtectedHistogramTests {
    @Test void binsBoundariesAndClipsInputsWithOneDrawPerBin() {
        AtomicInteger draws = new AtomicInteger();
        var dp = new DifferentialPrivacy(scale -> { assertEquals(2, scale); draws.incrementAndGet(); return 0; });
        var histogram = dp.privateHistogram(List.of(-1.0, 0.0, 9.0, 10.0, 99.0, 100.0, 101.0), 0, 100, 10, 1);
        assertEquals(List.of(3.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 3.0), histogram.counts());
        assertEquals(10, draws.get());
    }
    @Test void interpolatesAndNormalizesOnlyProtectedCounts() {
        var histogram = new ProtectedHistogram(0, 100, Collections.nCopies(10, 5.0));
        assertEquals(65, histogram.percentile(65));
        assertEquals(0, histogram.percentile(-10));
        assertEquals(100, histogram.percentile(100));
        assertEquals(100, histogram.percentile(110));
        double previous = 0;
        for (int score = 0; score <= 100; score++) {
            assertTrue(histogram.percentile(score) >= previous);
            previous = histogram.percentile(score);
        }
    }
    @Test void clampsNegativeCountsAndDoesNotResampleEmptyResult() {
        AtomicInteger draws = new AtomicInteger();
        var dp = new DifferentialPrivacy(scale -> { assertEquals(4, scale); draws.incrementAndGet(); return -100; });
        var histogram = dp.privateHistogram(List.of(65.0), 0, 100, 10, 0.5);
        assertEquals(Collections.nCopies(10, 0.0), histogram.counts());
        assertNull(histogram.percentile(65));
        assertEquals(10, draws.get());
    }
    @Test void rejectsInvalidInputsBeforeDrawingNoise() {
        var dp = new DifferentialPrivacy(scale -> { fail("Must validate first"); return 0; });
        assertThrows(IllegalArgumentException.class, () -> dp.privateHistogram(List.of(), 0, 100, 10, 1));
        assertThrows(IllegalArgumentException.class, () -> dp.privateHistogram(List.of(1.0), 0, 100, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> dp.privateHistogram(List.of(1.0), 0, 100, 10, 0));
        assertThrows(IllegalArgumentException.class, () -> dp.privateHistogram(Arrays.asList(1.0, null), 0, 100, 10, 1));
        assertThrows(IllegalArgumentException.class, () -> dp.privateHistogram(List.of(Double.NaN), 0, 100, 10, 1));
    }
}
