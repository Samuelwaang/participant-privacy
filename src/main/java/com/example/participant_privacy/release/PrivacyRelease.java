package com.example.participant_privacy.release;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import com.example.participant_privacy.privacy.PopulationSummaryEntity;

/** Append-only charge; only publication metadata transitions. No delete/refund API. */
@Entity
@Table(name = "privacy_release")
public class PrivacyRelease {
    @Id private Long summaryId;
    @MapsId @OneToOne(optional = false) @JoinColumn(name = "summary_id", updatable = false)
    private PopulationSummaryEntity summary;
    @Column(nullable = false, updatable = false, precision = 19, scale = 6) private BigDecimal cost;
    @Column(nullable = false, updatable = false, length = 4000) private String definition;
    @Column(nullable = false, updatable = false) private String label;
    @Column(nullable = false, updatable = false) private String units;
    @Column(nullable = false, updatable = false) private String generatedBy;
    @Column(nullable = false, updatable = false) private Instant generatedAt;
    @Column(nullable = false, updatable = false) private boolean legacy;
    private Instant publishedAt;
    private String publishedBy;
    protected PrivacyRelease() {}
    public PrivacyRelease(PopulationSummaryEntity summary, BigDecimal cost, String definition,
            String label, String units, String actor, boolean legacy) {
        this.summary = summary; this.cost = cost; this.definition = definition;
        this.label = label; this.units = units; generatedBy = actor; generatedAt = Instant.now(); this.legacy = legacy;
    }
    public Long getSummaryId() { return summaryId; }
    public String getMeasurement() { return summary.getMeasurement(); }
    public String getDatasetVersion() { return summary.getDatasetVersion(); }
    public BigDecimal getCost() { return cost; }
    public String getDefinition() { return definition; }
    public String getLabel() { return label; }
    public String getUnits() { return units; }
    public String getGeneratedBy() { return generatedBy; }
    public Instant getGeneratedAt() { return generatedAt; }
    public String getPublishedBy() { return publishedBy; }
    public Instant getPublishedAt() { return publishedAt; }
    public boolean isLegacy() { return legacy; }
    public boolean isPublished() { return publishedAt != null; }
    public void publish(String actor) { if (!isPublished()) { publishedAt = Instant.now(); publishedBy = actor; } }
}
