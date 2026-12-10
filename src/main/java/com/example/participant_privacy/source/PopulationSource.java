package com.example.participant_privacy.source;

/** Read-only boundary to adapt to the actual research database schema. */
public interface PopulationSource {
    PopulationSnapshot load();
    default boolean participantExists(String id) { return load().measurements().stream().anyMatch(row->row.participantId().equals(id)); }
    default PopulationSnapshot loadMeasurement(String measurement) {
        PopulationSnapshot snapshot=load();
        if(!snapshot.measurement().equals(measurement)) throw new IllegalStateException("Select a snapshot for this measurement.");
        return snapshot;
    }
    default PopulationSnapshot loadVersion(String version) {
        PopulationSnapshot snapshot=load();
        if(!snapshot.version().equals(version)) throw new IllegalStateException("Requested source snapshot is unavailable.");
        return snapshot;
    }
    default java.util.List<SnapshotInfo> snapshots() { throw new IllegalStateException("Snapshot listing is unavailable for this source."); }
    record SnapshotInfo(String id,String measurement,int declaredParticipants,boolean synthetic,boolean selectable) {}
}
