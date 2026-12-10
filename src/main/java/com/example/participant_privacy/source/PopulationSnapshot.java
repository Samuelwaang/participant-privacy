package com.example.participant_privacy.source;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;

/** One finite score per participant, for one immutable synthetic dataset version. */
public record PopulationSnapshot(String measurement, String version, List<Measurement> measurements) {
    public PopulationSnapshot {
        if (measurement == null || measurement.isBlank() || version == null || version.isBlank()
                || measurements == null || measurements.isEmpty()) {
            throw new IllegalArgumentException("A named, nonempty population snapshot is required.");
        }
        var ids = new HashSet<String>();
        for (Measurement item : measurements) {
            if (item == null || item.participantId() == null || item.participantId().isBlank()
                    || !Double.isFinite(item.value()) || !ids.add(item.participantId())) {
                throw new IllegalArgumentException("Each participant must have exactly one finite measurement.");
            }
        }
        measurements = measurements.stream().sorted(Comparator.comparing(Measurement::participantId)).toList();
    }

    public List<Double> values() {
        return measurements.stream().map(Measurement::value).toList();
    }

    public double scoreFor(String participantId) {
        return measurements.stream().filter(item -> item.participantId().equals(participantId))
                .findFirst().orElseThrow(() -> new IllegalStateException("Demo participant is missing."))
                .value();
    }

    // Internal integrity metadata, not a DP output. Never return this in API responses.
    public String fingerprint() {
        try {
            var bytes = new ByteArrayOutputStream();
            var out = new DataOutputStream(bytes);
            writeString(out, measurement);
            writeString(out, version);
            for (Measurement item : measurements) {
                writeString(out, item.participantId());
                out.writeDouble(item.value());
            }
            out.flush();
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()));
        } catch (java.io.IOException | java.security.NoSuchAlgorithmException exception) {
            throw new IllegalStateException("Cannot fingerprint source snapshot.", exception);
        }
    }

    private static void writeString(DataOutputStream out, String value) throws java.io.IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    public record Measurement(String participantId, double value) {}
}
