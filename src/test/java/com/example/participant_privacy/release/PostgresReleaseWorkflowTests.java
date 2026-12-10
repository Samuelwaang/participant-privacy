package com.example.participant_privacy.release;
import com.example.participant_privacy.operations.DatabaseMigration;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
/** Runs the actual release/locking/rollback suite against isolated PostgreSQL. */
@EnabledIfEnvironmentVariable(named="PP_TEST_URL",matches=".+")
class PostgresReleaseWorkflowTests extends ReleaseWorkflowTests {
    @org.springframework.beans.factory.annotation.Autowired JdbcTemplate jdbc;
    @org.junit.jupiter.api.Test void databaseWriteFailureRollsBackResultsAndCharge() {
        service.initialisePolicy("test");
        jdbc.execute("CREATE FUNCTION reject_test_release() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'simulated insert failure'; END; $$");
        jdbc.execute("CREATE TRIGGER reject_test_release BEFORE INSERT ON privacy_release FOR EACH ROW EXECUTE FUNCTION reject_test_release()");
        try {
            org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class,()->service.generate("test"));
            org.junit.jupiter.api.Assertions.assertEquals(0,summaries.count());
            org.junit.jupiter.api.Assertions.assertEquals(0,histograms.count());
            org.junit.jupiter.api.Assertions.assertEquals(0,releases.count());
            org.junit.jupiter.api.Assertions.assertEquals(0,service.status().spent().signum());
        } finally {
            jdbc.execute("DROP TRIGGER reject_test_release ON privacy_release");
            jdbc.execute("DROP FUNCTION reject_test_release()");
        }
    }
    @DynamicPropertySource static void postgres(DynamicPropertyRegistry properties) {
        var db=PostgresTestDatabase.connect();DatabaseMigration.migrate(db,false);
        properties.add("spring.datasource.url",()->System.getenv("PP_TEST_URL"));
        properties.add("spring.datasource.username",()->"postgres");properties.add("spring.datasource.password",()->"");
        properties.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");
        properties.add("spring.jpa.hibernate.ddl-auto",()->"validate");
    }
}
final class PostgresTestDatabase {
    static DriverManagerDataSource connect() {
        String url=System.getenv("PP_TEST_URL");
        if(url==null || !url.matches("jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/pp_test") || url.contains(":5432/"))
            throw new IllegalStateException("Requires isolated loopback pp_test on a non-default port.");
        var db=new DriverManagerDataSource(url,"postgres","");var jdbc=new JdbcTemplate(db);
        if(!"pp_test".equals(jdbc.queryForObject("SELECT current_database()",String.class)) || !"participant-privacy-isolated-test".equals(jdbc.queryForObject("SELECT current_setting('cluster_name')",String.class)))
            throw new IllegalStateException("Not the isolated test cluster; refusing destructive tests.");
        return db;
    }
}
