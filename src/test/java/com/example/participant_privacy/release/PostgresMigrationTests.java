package com.example.participant_privacy.release;
import com.example.participant_privacy.operations.DatabaseMigration;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.core.io.ClassPathResource;
import static org.junit.jupiter.api.Assertions.*;
@EnabledIfEnvironmentVariable(named="PP_TEST_URL",matches=".+")
class PostgresMigrationTests {
    DriverManagerDataSource db;JdbcTemplate jdbc;
    @BeforeEach void resetDisposableSchema() {
        db=PostgresTestDatabase.connect();jdbc=new JdbcTemplate(db);jdbc.execute("DROP SCHEMA public CASCADE");jdbc.execute("CREATE SCHEMA public");
    }
    @AfterEach void cleanDisposableSchema() { jdbc.execute("DROP SCHEMA public CASCADE");jdbc.execute("CREATE SCHEMA public"); }
    @Test void freshMigrationIsRepeatableAndEnforcesConstraints() {
        DatabaseMigration.migrate(db,false);DatabaseMigration.migrate(db,false);
        assertEquals(7,jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE type='SQL' AND success",Integer.class));
        assertThrows(Exception.class,()->jdbc.update("INSERT INTO population_histogram VALUES (999,1,0,100,CURRENT_TIMESTAMP,'1','0,100')"));
        jdbc.update("INSERT INTO app_user VALUES (1,'user','p1','hash',TRUE,TRUE,NULL,0,0,'PARTICIPANT')");
        assertThrows(Exception.class,()->jdbc.update("INSERT INTO app_user VALUES (2,'user','p2','hash',TRUE,TRUE,NULL,0,0,'PARTICIPANT')"));
        assertThrows(Exception.class,()->jdbc.update("INSERT INTO app_user VALUES (3,'other','p1','hash',TRUE,TRUE,NULL,0,0,'PARTICIPANT')"));
    }
    @Test void administratorsNeedNoParticipantMappingAndRolesAreConstrained() {
        DatabaseMigration.migrate(db,false);
        jdbc.update("INSERT INTO app_user VALUES (1,'admin',NULL,'hash',TRUE,TRUE,NULL,0,0,'ADMIN')");
        jdbc.update("INSERT INTO app_user VALUES (2,'admin2',NULL,'hash',TRUE,TRUE,NULL,0,0,'ADMIN')");
        assertThrows(Exception.class,()->jdbc.update("INSERT INTO app_user VALUES (3,'invalid',NULL,'hash',TRUE,TRUE,NULL,0,0,'PARTICIPANT')"));
        assertThrows(Exception.class,()->jdbc.update("INSERT INTO app_user VALUES (4,'linked','p1','hash',TRUE,TRUE,NULL,0,0,'ADMIN')"));
        assertThrows(Exception.class,()->jdbc.update("INSERT INTO app_user VALUES (5,'unknown',NULL,'hash',TRUE,TRUE,NULL,0,0,'SUPERADMIN')"));
    }
    @Test void syntheticResetRequiresConfirmationAndPreservesAccounts() throws Exception {
        jdbc.execute("CREATE DATABASE participant_privacy_demo");
        var demo=new DriverManagerDataSource(System.getenv("PP_TEST_URL").replace("/pp_test","/participant_privacy_demo"),"postgres","");
        try {
            DatabaseMigration.migrate(demo,false);
            var target=new JdbcTemplate(demo);
            target.update("INSERT INTO app_user VALUES (1,'admin',NULL,'hash',FALSE,TRUE,NULL,0,0,'ADMIN')");
            target.update("INSERT INTO privacy_budget VALUES (1,6,0,0,CURRENT_TIMESTAMP,'operator')");
            String script=java.nio.file.Files.readString(java.nio.file.Path.of("database/reset-synthetic-demo.sql")).replace("\uFEFF","");
            try(var connection=demo.getConnection();var statement=connection.createStatement()) {
                assertThrows(java.sql.SQLException.class,()->statement.execute(script));
                statement.execute("ROLLBACK");
                assertEquals(1,target.queryForObject("SELECT count(*) FROM privacy_budget",Integer.class));
                statement.execute("SET participant_privacy.confirm_synthetic_reset='yes'");statement.execute(script);
            }
            assertEquals(0,target.queryForObject("SELECT count(*) FROM privacy_budget",Integer.class));
            assertEquals(1,target.queryForObject("SELECT count(*) FROM app_user",Integer.class));
            assertEquals(7,target.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE type='SQL'",Integer.class));
        } finally { jdbc.execute("DROP DATABASE participant_privacy_demo WITH (FORCE)"); }
    }
    @Test void syntheticExtensionAddsTwoMeasurementsWithoutOverwritingScores() throws Exception {
        jdbc.execute("CREATE DATABASE participant_source_demo");
        var demo=new DriverManagerDataSource(System.getenv("PP_TEST_URL").replace("/pp_test","/participant_source_demo"),"postgres","");
        try {
            var target=new JdbcTemplate(demo);
            target.execute("CREATE SCHEMA synthetic_source");
            target.execute("CREATE TABLE synthetic_source.dataset_snapshots(snapshot_id VARCHAR PRIMARY KEY,measurement_code VARCHAR,expected_participant_count INTEGER,synthetic BOOLEAN)");
            target.execute("CREATE TABLE synthetic_source.participants(participant_id VARCHAR PRIMARY KEY)");
            target.execute("CREATE TABLE synthetic_source.participant_measurements(snapshot_id VARCHAR,participant_id VARCHAR,measurement_value DOUBLE PRECISION,PRIMARY KEY(snapshot_id,participant_id))");
            target.update("INSERT INTO synthetic_source.dataset_snapshots VALUES ('dummy-v1','simulated-score',500,TRUE)");
            String script=java.nio.file.Files.readString(java.nio.file.Path.of("database/03-extend-synthetic-demo.sql")).replace("\uFEFF","");
            target.execute(script);target.execute(script);
            assertEquals(1000,target.queryForObject("SELECT count(*) FROM synthetic_source.participant_measurements",Integer.class));
            target.update("UPDATE synthetic_source.participant_measurements SET measurement_value=99 WHERE snapshot_id='dummy-v2' AND participant_id='demo-003'");
            target.execute(script);
            assertEquals(99,target.queryForObject("SELECT measurement_value FROM synthetic_source.participant_measurements WHERE snapshot_id='dummy-v2' AND participant_id='demo-003'",Integer.class));
        } finally { jdbc.execute("DROP DATABASE participant_source_demo WITH (FORCE)"); }
    }
    @Test void explicitAdoptionPreservesAccountResultsAndSpending() {
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V1__application_schema.sql")).execute(db);
        jdbc.update("INSERT INTO app_user VALUES (1,'user','p1','unchanged-hash',FALSE,TRUE,NULL,7,2)");
        jdbc.update("INSERT INTO demo_population_summary VALUES (1,'score','v1',51.25,0,100,1,500,CURRENT_TIMESTAMP,'fingerprint')");
        jdbc.update("INSERT INTO population_histogram VALUES (1,1,0,100,CURRENT_TIMESTAMP,'12.5,487.5')");
        jdbc.update("INSERT INTO privacy_budget VALUES (1,6,2,0,CURRENT_TIMESTAMP,'operator')");
        jdbc.update("INSERT INTO privacy_release VALUES (1,2,'settings','score','points','operator',CURRENT_TIMESTAMP,FALSE,CURRENT_TIMESTAMP,'reviewer')");
        assertThrows(IllegalStateException.class,()->DatabaseMigration.migrate(db,false));
        DatabaseMigration.migrate(db,true);DatabaseMigration.migrate(db,true);
        assertEquals("PARTICIPANT",jdbc.queryForObject("SELECT account_role FROM app_user",String.class));
        assertEquals("unchanged-hash",jdbc.queryForObject("SELECT password_hash FROM app_user",String.class));
        assertEquals(7,jdbc.queryForObject("SELECT credential_version FROM app_user",Integer.class));
        assertEquals("BOTH",jdbc.queryForObject("SELECT statistics FROM demo_population_summary",String.class));
        assertEquals(51.25,jdbc.queryForObject("SELECT protected_mean FROM demo_population_summary",Double.class));
        assertEquals("12.5,487.5",jdbc.queryForObject("SELECT protected_counts FROM population_histogram",String.class));
        assertNull(jdbc.queryForObject("SELECT bin_boundaries FROM population_histogram",String.class));
        assertEquals(2,jdbc.queryForObject("SELECT spent_epsilon FROM privacy_budget",Integer.class));
        assertNotNull(jdbc.queryForObject("SELECT published_at FROM privacy_release",java.sql.Timestamp.class));
    }
    @Test void unknownLegacySchemaIsRefusedWithoutCreatingHistory() {
        jdbc.execute("CREATE TABLE unrelated(id INTEGER)");assertThrows(IllegalStateException.class,()->DatabaseMigration.migrate(db,true));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM information_schema.tables WHERE table_name='flyway_schema_history'",Integer.class));
    }
    @Test void sourceReaderUsesPostgresAndRejectsChangedCount() {
        DatabaseMigration.migrate(db,false);
        jdbc.execute("CREATE SCHEMA IF NOT EXISTS synthetic_source");
        try {
            jdbc.execute("CREATE TABLE synthetic_source.dataset_snapshots(snapshot_id VARCHAR PRIMARY KEY,measurement_code VARCHAR,expected_participant_count INTEGER,synthetic BOOLEAN)");
            jdbc.execute("CREATE TABLE synthetic_source.participants(participant_id VARCHAR PRIMARY KEY)");
            jdbc.execute("CREATE TABLE synthetic_source.participant_measurements(snapshot_id VARCHAR,participant_id VARCHAR,measurement_value DOUBLE PRECISION)");
            jdbc.update("INSERT INTO synthetic_source.dataset_snapshots VALUES ('test','score',2,TRUE)");
            jdbc.update("INSERT INTO synthetic_source.participants VALUES ('p1'),('p2')");
            jdbc.update("INSERT INTO synthetic_source.participant_measurements VALUES ('test','p1',25),('test','p2',75)");
            var definition=new MeasurementDefinition("score","Demo","points",0,100,java.util.List.of(0.0,50.0,100.0),java.math.BigDecimal.ONE,java.math.BigDecimal.ONE);
            var source=new com.example.participant_privacy.source.JdbcPopulationSource(System.getenv("PP_TEST_URL"),"postgres","","test",definition);
            assertEquals(25,source.load().scoreFor("p1"));
            assertEquals("test",source.snapshots().get(0).id());
            assertTrue(source.snapshots().get(0).selectable());
            assertEquals("source:test",source.loadVersion("source:test").version());
            assertThrows(IllegalStateException.class,()->source.loadVersion("source:missing"));
            jdbc.update("INSERT INTO source_selection(measurement,snapshot_id,selected_by,selected_at) VALUES ('score','test','operator',CURRENT_TIMESTAMP)");
            assertEquals("test",jdbc.queryForObject("SELECT snapshot_id FROM source_selection",String.class));
            String before=source.load().fingerprint();
            jdbc.update("UPDATE synthetic_source.participant_measurements SET measurement_value=26 WHERE participant_id='p1'");
            assertNotEquals(before,source.load().fingerprint());
            jdbc.update("UPDATE synthetic_source.dataset_snapshots SET expected_participant_count=3");
            assertThrows(IllegalStateException.class,source::load);
        } finally { jdbc.execute("DROP SCHEMA synthetic_source CASCADE"); }
    }
    @Test void wrongLegacyTypesAreRefusedBeforeBaseline() {
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V1__application_schema.sql")).execute(db);
        jdbc.execute("ALTER TABLE privacy_budget ALTER COLUMN spent_epsilon TYPE DOUBLE PRECISION");
        assertThrows(IllegalStateException.class,()->DatabaseMigration.migrate(db,true));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM information_schema.tables WHERE table_name='flyway_schema_history'",Integer.class));
    }
    @Test void currentHistogramBoundariesSurviveAdoption() {
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V1__application_schema.sql"),new ClassPathResource("db/migration/V2__explicit_histogram_boundaries.sql")).execute(db);
        jdbc.update("INSERT INTO demo_population_summary VALUES (1,'score','v1',50,0,100,1,500,CURRENT_TIMESTAMP,'fingerprint')");
        jdbc.update("INSERT INTO population_histogram VALUES (1,1,0,100,CURRENT_TIMESTAMP,'2,3','0,20,100')");
        DatabaseMigration.migrate(db,true);assertEquals("0,20,100",jdbc.queryForObject("SELECT bin_boundaries FROM population_histogram",String.class));
    }
}
