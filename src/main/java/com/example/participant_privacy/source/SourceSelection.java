package com.example.participant_privacy.source;
import jakarta.persistence.*;
import java.time.Instant;
@Entity
@Table(name="source_selection")
public class SourceSelection {
    @Id @Column(length=64) private String measurement;
    @Column(nullable=false,length=64) private String snapshotId;
    @Column(nullable=false,length=120) private String selectedBy;
    @Column(nullable=false) private Instant selectedAt;
    @Version private long version;
    protected SourceSelection() {}
    public SourceSelection(String measurement,String snapshotId,String actor) { this.measurement=measurement;select(snapshotId,actor); }
    public void select(String snapshotId,String actor) { this.snapshotId=snapshotId;selectedBy=actor;selectedAt=Instant.now(); }
    public String getSnapshotId() { return snapshotId; }
    public String getSelectedBy() { return selectedBy; }
    public Instant getSelectedAt() { return selectedAt; }
}
