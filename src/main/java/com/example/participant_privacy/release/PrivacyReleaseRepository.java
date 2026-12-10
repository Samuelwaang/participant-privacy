package com.example.participant_privacy.release;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PrivacyReleaseRepository extends JpaRepository<PrivacyRelease, Long> {
    java.util.Optional<PrivacyRelease> findFirstBySummaryMeasurementAndPublishedAtIsNotNullOrderByPublishedAtDescSummaryIdDesc(String measurement);
}
