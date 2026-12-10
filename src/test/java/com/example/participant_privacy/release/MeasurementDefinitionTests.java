package com.example.participant_privacy.release;

import com.example.participant_privacy.privacy.ProtectedHistogram;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MeasurementDefinitionTests {
    @Test void rejectsUnorderedEdgesAndBoundsMismatch() {
        assertThrows(IllegalArgumentException.class, () -> definition(List.of(0.0, 30.0, 20.0, 100.0)));
        assertThrows(IllegalArgumentException.class, () -> definition(List.of(0.0, 50.0, 90.0)));
        assertThrows(IllegalArgumentException.class, () -> definition(List.of(0.0, 0.0, 100.0)));
        assertThrows(IllegalArgumentException.class, () -> definition(List.of(0.0, Double.NaN, 100.0)));
    }
    @Test void unequalBinsUseTheirOwnWidthsForPercentiles() {
        var histogram = new ProtectedHistogram(definition(List.of(0.0, 20.0, 100.0)).binBoundaries(), List.of(20.0, 80.0));
        assertEquals(10, histogram.percentile(10));
        assertEquals(20, histogram.percentile(20));
        assertEquals(60, histogram.percentile(60));
        assertEquals(100, histogram.percentile(100));
    }
    private MeasurementDefinition definition(List<Double> boundaries) {
        return new MeasurementDefinition("score", "Demo score", "points", 0, 100, boundaries, BigDecimal.ONE, BigDecimal.ONE);
    }
}
