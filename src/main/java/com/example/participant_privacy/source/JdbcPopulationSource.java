package com.example.participant_privacy.source;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import com.example.participant_privacy.source.PopulationSnapshot.Measurement;
import com.example.participant_privacy.release.MeasurementDefinition;

@Component
@Profile("source-demo")
public class JdbcPopulationSource implements PopulationSource {
    // This is deliberately not a Spring DataSource bean: JPA still owns the app database.
    private final DataSource source;
    private final String snapshotId;
    private final MeasurementDefinition definition;
    private SourceSelectionRepository selections;
    @org.springframework.beans.factory.annotation.Autowired
    public void useSelections(SourceSelectionRepository selections) { this.selections=selections; }


    public JdbcPopulationSource(@Value("${source.datasource.url}") String url,
            @Value("${source.datasource.username}") String username,
            @Value("${source.datasource.password}") String password,
            @Value("${source.snapshot-id}") String snapshotId, MeasurementDefinition definition) {
        this.source = new DriverManagerDataSource(url, username, password);
        this.snapshotId = snapshotId;
        this.definition = definition;
    }

    @Override
    public PopulationSnapshot load() { return loadMeasurement(definition.id()); }

    @Override
    public PopulationSnapshot loadMeasurement(String measurement) {
        String selected=selections==null ? null : selections.findById(measurement).map(SourceSelection::getSnapshotId).orElse(null);
        if(selected==null && definition.id().equals(measurement)) selected=snapshotId;
        if(selected==null) throw new IllegalStateException("Select a source snapshot for "+measurement+" first.");
        var snapshot=loadVersion("source:"+selected);
        if(!measurement.equals(snapshot.measurement())) throw new IllegalStateException("Snapshot measurement does not match the requested measurement.");
        return snapshot;
    }

    @Override
    public boolean participantExists(String id) {
        try(Connection connection=source.getConnection()) {
            connection.setReadOnly(true);
            try(var statement=connection.prepareStatement("SELECT participant_id FROM synthetic_source.participants WHERE participant_id=?")) {
                statement.setQueryTimeout(10);statement.setString(1,id);
                try(var rows=statement.executeQuery()) { return rows.next(); }
            }
        } catch(SQLException ex) { throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Source participant registry is unavailable."); }
    }
    @Override
    public java.util.List<SnapshotInfo> snapshots() {
        var rows=new ArrayList<SnapshotInfo>();
        try(Connection connection=source.getConnection()) {
            connection.setReadOnly(true);
            try(var statement=connection.prepareStatement("SELECT snapshot_id,measurement_code,expected_participant_count,synthetic FROM synthetic_source.dataset_snapshots ORDER BY snapshot_id")) {
                statement.setQueryTimeout(10);
                try(var result=statement.executeQuery()) {
                    while(result.next()) {
                        String id=result.getString(1), measurement=result.getString(2);
                        int count=result.getInt(3); boolean synthetic=result.getBoolean(4);
                        rows.add(new SnapshotInfo(id,measurement,count,synthetic,synthetic && measurement!=null && !measurement.isBlank() && measurement.length()<=64 && count>0));
                    }
                }
            }
            return java.util.List.copyOf(rows);
        } catch(SQLException ex) { throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Source snapshot list is unavailable."); }
    }

    @Override
    public PopulationSnapshot loadVersion(String version) {
        if(version==null || !version.startsWith("source:") || version.length()<=7 || version.length()>71)
            throw new IllegalArgumentException("Invalid source snapshot ID.");
        String snapshotId=version.substring(7);
        try (Connection connection = source.getConnection()) {
            connection.setReadOnly(true);
            connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            connection.setAutoCommit(false);
            String measurement;
            int expectedCount;
            try (var statement = connection.prepareStatement("""
                    SELECT measurement_code, expected_participant_count, synthetic
                    FROM synthetic_source.dataset_snapshots WHERE snapshot_id = ?
                    """)) {
                statement.setQueryTimeout(10);
                statement.setString(1, snapshotId);
                try (var rows = statement.executeQuery()) {
                    if (!rows.next() || !rows.getBoolean("synthetic")) {
                        throw new IllegalStateException("A marked synthetic source snapshot is required.");
                    }
                    measurement = rows.getString("measurement_code");
                    expectedCount = rows.getInt("expected_participant_count");
                    if (measurement == null || measurement.isBlank() || expectedCount <= 0) {
                        throw new IllegalStateException("Unsupported source measurement or population size.");
                    }
                }
            }
            var measurements = new ArrayList<Measurement>();
            try (var statement = connection.prepareStatement("""
                    SELECT m.participant_id, m.measurement_value, p.participant_id AS known_participant
                    FROM synthetic_source.participant_measurements m
                    LEFT JOIN synthetic_source.participants p ON p.participant_id = m.participant_id
                    WHERE m.snapshot_id = ? ORDER BY m.participant_id
                    """)) {
                statement.setQueryTimeout(10);
                statement.setString(1, snapshotId);
                try (var rows = statement.executeQuery()) {
                    while (rows.next()) {
                        if(rows.getString("known_participant")==null) throw new IllegalStateException("Source contains an unknown participant ID.");
                        double value = rows.getDouble("measurement_value");
                        if (rows.wasNull()) throw new IllegalStateException("Source contains a missing measurement.");
                        measurements.add(new Measurement(rows.getString("participant_id"), value));
                    }
                }
            }
            if (measurements.size() != expectedCount) {
                throw new IllegalStateException("Source count does not match its declared fixed population size.");
            }
            var snapshot = new PopulationSnapshot(measurement, "source:" + snapshotId, measurements);
            connection.commit();
            return snapshot;
        } catch (SQLException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Synthetic source database is unavailable; check its connection settings.");
        }
    }
}
