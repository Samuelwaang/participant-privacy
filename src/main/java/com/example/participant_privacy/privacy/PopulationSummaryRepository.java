package com.example.participant_privacy.privacy;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PopulationSummaryRepository extends JpaRepository<PopulationSummaryEntity, Long> {
    Optional<PopulationSummaryEntity> findByMeasurementAndDatasetVersion(
            String measurement, String datasetVersion);
}
