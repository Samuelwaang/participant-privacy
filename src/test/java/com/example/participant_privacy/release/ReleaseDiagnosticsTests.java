package com.example.participant_privacy.release;
import com.example.participant_privacy.operations.ReleaseDiagnostics;
import com.example.participant_privacy.source.*;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.core.io.ClassPathResource;
import static org.junit.jupiter.api.Assertions.*;
class ReleaseDiagnosticsTests {
    DriverManagerDataSource db; JdbcTemplate jdbc;
    final MeasurementDefinition definition = new MeasurementDefinition("score","Demo","points",0,100,List.of(0.0,50.0,100.0),BigDecimal.ONE,BigDecimal.ONE);
    final PopulationSnapshot snapshot = new PopulationSnapshot("score","v1",List.of(new PopulationSnapshot.Measurement("secret-id",65)));
    @BeforeEach void setup() {
        db=new DriverManagerDataSource("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=PostgreSQL;DB_CLOSE_DELAY=-1","sa","");jdbc=new JdbcTemplate(db);
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V1__application_schema.sql"),new ClassPathResource("db/migration/V2__explicit_histogram_boundaries.sql")).execute(db);
    }
    String code() { return ReleaseDiagnostics.inspect(db,()->snapshot,definition).code(); }
    void policy(int spent) { jdbc.update("INSERT INTO privacy_budget VALUES (1,6,?,0,CURRENT_TIMESTAMP,'test')",spent); }
    void summary() { jdbc.update("INSERT INTO demo_population_summary VALUES (1,'score','v1',55,0,100,1,1,CURRENT_TIMESTAMP,?)",snapshot.fingerprint()); }
    void release() { jdbc.update("INSERT INTO privacy_release VALUES (1,2,?,'Demo','points','test',CURRENT_TIMESTAMP,FALSE,NULL,NULL)",definition.signature()); }
    void histogram() { jdbc.update("INSERT INTO population_histogram VALUES (1,1,0,100,CURRENT_TIMESTAMP,'1,1','0,50,100')"); }
    @Test void detectsPolicyAndMissingReleaseWithoutWriting() {
        assertEquals("POLICY_MISSING",code());assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM privacy_budget",Integer.class));
        policy(0);assertEquals("RELEASE_MISSING",code());assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM demo_population_summary",Integer.class));
    }
    @Test void detectsLegacyDraftPublishedAndMalformedHistogramWithoutExposingScores() {
        policy(0);summary();assertEquals("LEGACY_ADOPTION_REQUIRED",code());release();jdbc.update("UPDATE privacy_budget SET spent_epsilon=2");
        assertEquals("HISTOGRAM_MISSING",code());histogram();assertEquals("DRAFT",code());
        var text=ReleaseDiagnostics.inspect(db,()->snapshot,definition).format();
        assertTrue(text.contains("publish -ReleaseId 1"));assertFalse(text.contains("secret-id"));assertFalse(text.contains(snapshot.fingerprint()));assertFalse(text.contains("55"));
        jdbc.update("UPDATE privacy_release SET published_at=CURRENT_TIMESTAMP");assertEquals("READY",code());
        jdbc.update("UPDATE population_histogram SET protected_counts='NaN,1'");assertEquals("HISTOGRAM_INVALID",code());
    }
    @Test void detectsLedgerMismatchSourceChangeAndExhaustion() {
        policy(2);assertEquals("LEDGER_MISMATCH",code());summary();release();histogram();
        jdbc.update("UPDATE demo_population_summary SET source_fingerprint='changed'");assertEquals("SOURCE_CHANGED",code());
        jdbc.update("UPDATE privacy_budget SET spent_epsilon=6,historical_epsilon=4");
        assertEquals("BUDGET_EXHAUSTED",ReleaseDiagnostics.inspect(db,()->new PopulationSnapshot("score","v2",snapshot.measurements()),definition).code());
    }
    @Test void standaloneSettingsBindWithoutStartingApplication() throws Exception {
        var settings=new com.example.participant_privacy.operations.LocalSettings();
        assertEquals("simulated-score",settings.definition().id());
        assertEquals(11,settings.definition().binBoundaries().size());
    }
    @Test void readyAndDraftRemainUsableAtZeroBudget() {
        policy(2);summary();release();histogram();
        jdbc.update("UPDATE privacy_budget SET total_epsilon=2");
        assertEquals("DRAFT",code());
        jdbc.update("UPDATE privacy_release SET published_at=CURRENT_TIMESTAMP");assertEquals("READY",code());
    }
    @Test void diagnosesMissingBoundaryMigration() {
        jdbc.execute("ALTER TABLE population_histogram DROP COLUMN bin_boundaries");
        assertEquals("SCHEMA_UNAVAILABLE",code());
    }
    @Test void distinguishesSourceAndSchemaFailures() {
        assertEquals("SOURCE_UNAVAILABLE_OR_INVALID",ReleaseDiagnostics.inspect(db,()->{throw new IllegalStateException("secret");},definition).code());
        jdbc.execute("DROP TABLE privacy_release");assertEquals("SCHEMA_UNAVAILABLE",code());
    }
}
