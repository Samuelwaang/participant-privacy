package com.example.participant_privacy.release;

import java.math.BigDecimal;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("demo.budget")
public record DemoBudgetSettings(BigDecimal totalEpsilon, BigDecimal historicalEpsilon) {
    public DemoBudgetSettings {
        MeasurementDefinition.validateEpsilon(totalEpsilon);
        if (historicalEpsilon == null || historicalEpsilon.signum() < 0 || historicalEpsilon.scale() > 6
                || historicalEpsilon.compareTo(totalEpsilon) > 0) throw new IllegalArgumentException("Invalid historical epsilon.");
    }
}
