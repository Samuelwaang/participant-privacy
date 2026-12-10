package com.example.participant_privacy.release;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

/** A single conservative account for all releases in this application DB; never reset by snapshot/version. */
@Entity
@Table(name = "privacy_budget")
public class PrivacyBudget {
    @Id private Long id;
    @Column(nullable = false, updatable = false, precision = 19, scale = 6) private BigDecimal totalEpsilon;
    @Column(nullable = false, precision = 19, scale = 6) private BigDecimal spentEpsilon;
    @Column(nullable = false, updatable = false, precision = 19, scale = 6) private BigDecimal historicalEpsilon;
    @Column(nullable = false, updatable = false) private Instant createdAt;
    @Column(nullable = false, updatable = false) private String createdBy;
    protected PrivacyBudget() {}
    public PrivacyBudget(DemoBudgetSettings settings, String actor) {
        id = 1L; totalEpsilon = settings.totalEpsilon(); historicalEpsilon = settings.historicalEpsilon();
        spentEpsilon = historicalEpsilon; createdAt = Instant.now(); createdBy = actor;
    }
    public BigDecimal getTotalEpsilon() { return totalEpsilon; }
    public BigDecimal getSpentEpsilon() { return spentEpsilon; }
    public BigDecimal getHistoricalEpsilon() { return historicalEpsilon; }
    public void charge(BigDecimal cost) {
        if (cost.signum() <= 0 || spentEpsilon.add(cost).compareTo(totalEpsilon) > 0) {
            throw new IllegalStateException("Demo privacy budget exhausted; release was not generated.");
        }
        spentEpsilon = spentEpsilon.add(cost);
    }
}
