package com.example.participant_privacy.release;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
public interface MeasurementRevisionRepository extends JpaRepository<MeasurementRevision,Long> {
    @org.springframework.data.jpa.repository.Query("select distinct r.measurement from MeasurementRevision r order by r.measurement")
    java.util.List<String> measurementIds();
    Optional<MeasurementRevision> findFirstByMeasurementOrderByIdDesc(String measurement);
}
