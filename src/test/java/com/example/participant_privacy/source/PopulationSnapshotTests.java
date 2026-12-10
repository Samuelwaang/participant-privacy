package com.example.participant_privacy.source;

import java.util.List;
import org.junit.jupiter.api.Test;
import com.example.participant_privacy.source.PopulationSnapshot.Measurement;
import static org.junit.jupiter.api.Assertions.*;

class PopulationSnapshotTests {
    @Test
    void fingerprintsAreIndependentOfRowOrderButDetectChangedValues() {
        var first = new PopulationSnapshot("score", "v1", List.of(new Measurement("b", 20), new Measurement("a", 10)));
        var reordered = new PopulationSnapshot("score", "v1", List.of(new Measurement("a", 10), new Measurement("b", 20)));
        var changed = new PopulationSnapshot("score", "v1", List.of(new Measurement("a", 11), new Measurement("b", 20)));
        assertEquals(first.fingerprint(), reordered.fingerprint());
        assertNotEquals(first.fingerprint(), changed.fingerprint());
        assertEquals(10, first.scoreFor("a"));
    }

    @Test
    void rejectsDuplicateParticipantsAndInvalidMeasurements() {
        assertThrows(IllegalArgumentException.class, () -> new PopulationSnapshot("score", "v1",
                List.of(new Measurement("a", 10), new Measurement("a", 20))));
        assertThrows(IllegalArgumentException.class, () -> new PopulationSnapshot("score", "v1",
                List.of(new Measurement("a", Double.NaN))));
        assertThrows(IllegalArgumentException.class, () -> new PopulationSnapshot("score", "v1", List.of()));
    }
}
