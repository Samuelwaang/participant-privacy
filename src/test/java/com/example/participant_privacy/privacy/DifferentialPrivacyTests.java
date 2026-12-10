package com.example.participant_privacy.privacy;

import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DifferentialPrivacyTests {

    @Test
    void laplaceSamplerUsesSuppliedSecureRandomOnEachCall() {
        // Test-only uniform draws. Production uses the public, auto-seeded constructor.
        class ControlledRandom extends SecureRandom {
            private int draws;

            @Override
            public double nextDouble() {
                return ++draws == 1 ? 0.75 : 0.25;
            }
        }
        ControlledRandom random = new ControlledRandom();
        DifferentialPrivacy privacy = new DifferentialPrivacy(random);
        List<Double> values = List.of(42.0, 58.0, 65.0, 71.0, 49.0);

        // Laplace inverse CDF at 0.75/0.25 gives +/- scale * ln(2).
        assertEquals(57.0 + 20.0 * Math.log(2.0),
                privacy.privateMean(values, 0, 100, 1), 1e-12);
        assertEquals(57.0 - 20.0 * Math.log(2.0),
                privacy.privateMean(values, 0, 100, 1), 1e-12);
        assertEquals(2, random.draws);
    }

    @Test
    void addsNoiseCalibratedToPublicRangePopulationAndEpsilon() {
        DifferentialPrivacy privacy = new DifferentialPrivacy(scale -> {
            assertEquals(10.0, scale, 1e-12); // 100 / (5 * 2)
            return 3.0;
        });
        assertEquals(60.0,
                privacy.privateMean(List.of(42.0, 58.0, 65.0, 71.0, 49.0), 0, 100, 2),
                1e-12);
    }

    @Test
    void clipsInputsWithoutModifyingThem() {
        List<Double> values = List.of(-20.0, 40.0, 180.0);
        DifferentialPrivacy privacy = new DifferentialPrivacy(scale -> 0);
        assertEquals(140.0 / 3, privacy.privateMean(values, 0, 100, 1), 1e-12);
        assertEquals(List.of(-20.0, 40.0, 180.0), values);
    }

    @Test
    void largerPopulationReducesNoiseScale() {
        DifferentialPrivacy privacy = new DifferentialPrivacy(scale -> {
            assertEquals(0.1, scale, 1e-12);
            return 0;
        });
        assertEquals(50, privacy.privateMean(Collections.nCopies(1000, 50.0), 0, 100, 1), 1e-9);
    }

    @Test
    void supportsSingleParticipantAndNegativeBounds() {
        DifferentialPrivacy privacy = new DifferentialPrivacy(scale -> {
            assertEquals(40, scale, 1e-12);
            return -2;
        });
        assertEquals(-7, privacy.privateMean(List.of(-5.0), -10, 10, 0.5));
    }

    @Test
    void clampsNoisyResultToPublicBounds() {
        assertEquals(100, new DifferentialPrivacy(scale -> 200)
                .privateMean(List.of(50.0), 0, 100, 1));
        assertEquals(0, new DifferentialPrivacy(scale -> -200)
                .privateMean(List.of(50.0), 0, 100, 1));
    }

    @Test
    void rejectsInvalidInputsBeforeSampling() {
        DifferentialPrivacy privacy = new DifferentialPrivacy(scale -> {
            fail("Invalid input must not reach the sampler.");
            return 0;
        });
        assertThrows(IllegalArgumentException.class, () -> privacy.privateMean(null, 0, 100, 1));
        assertThrows(IllegalArgumentException.class, () -> privacy.privateMean(List.of(), 0, 100, 1));
        for (Double invalid : Arrays.asList(null, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertThrows(IllegalArgumentException.class,
                    () -> privacy.privateMean(Arrays.asList(50.0, invalid), 0, 100, 1));
        }
        for (double epsilon : new double[]{0, -1, Double.NaN, Double.POSITIVE_INFINITY, Double.MIN_VALUE}) {
            assertThrows(IllegalArgumentException.class,
                    () -> privacy.privateMean(List.of(50.0), 0, 100, epsilon));
        }
        for (double[] bounds : new double[][]{{10, 10}, {20, 10}, {0, Double.NaN},
                {Double.NEGATIVE_INFINITY, 100}, {-Double.MAX_VALUE, Double.MAX_VALUE}}) {
            assertThrows(IllegalArgumentException.class,
                    () -> privacy.privateMean(List.of(50.0), bounds[0], bounds[1], 1));
        }
    }
}
