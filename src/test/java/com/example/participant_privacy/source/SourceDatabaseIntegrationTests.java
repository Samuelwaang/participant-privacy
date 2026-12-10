package com.example.participant_privacy.source;

import com.example.participant_privacy.privacy.*;
import com.example.participant_privacy.release.*;
import org.junit.jupiter.api.BeforeEach;
import com.example.participant_privacy.auth.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import com.jayway.jsonpath.JsonPath;
import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "security.auth-attempts-per-minute=1000", "spring.datasource.url=jdbc:h2:mem:source-app-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.jpa.hibernate.ddl-auto=create-drop"
})
@ActiveProfiles("source-demo")
class SourceDatabaseIntegrationTests {
    private static final String SOURCE_URL = "jdbc:h2:mem:external-source-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1";
    private static JdbcTemplate raw;

    @DynamicPropertySource
    static void sourceDatabase(DynamicPropertyRegistry properties) {
        raw = new JdbcTemplate(new DriverManagerDataSource(SOURCE_URL, "sa", ""));
        raw.execute("CREATE SCHEMA synthetic_source");
        raw.execute("CREATE TABLE synthetic_source.participants (participant_id VARCHAR(64) PRIMARY KEY)");
        raw.execute("CREATE TABLE synthetic_source.dataset_snapshots (snapshot_id VARCHAR(64) PRIMARY KEY, measurement_code VARCHAR(64), expected_participant_count INT, synthetic BOOLEAN)");
        raw.execute("CREATE TABLE synthetic_source.participant_measurements (snapshot_id VARCHAR(64), participant_id VARCHAR(64), measurement_value DOUBLE PRECISION, PRIMARY KEY(snapshot_id, participant_id))");
        raw.update("INSERT INTO synthetic_source.dataset_snapshots VALUES ('test-v1', 'simulated-score', 500, TRUE)");
        for (int n = 1; n <= 500; n++) {
            String id = "demo-%03d".formatted(n);
            raw.update("INSERT INTO synthetic_source.participants VALUES (?)", id);
            raw.update("INSERT INTO synthetic_source.participant_measurements VALUES ('test-v1', ?, ?)", id, n == 3 ? 72.0 : 30 + ((n * 17) % 61));
        }
        properties.add("source.datasource.url", () -> SOURCE_URL);
        properties.add("source.datasource.username", () -> "sa");
        properties.add("source.datasource.password", () -> "");
        properties.add("source.snapshot-id", () -> "test-v1");
    }

    @Autowired PopulationSummaryService summaries;
    @Autowired ReleaseService releaseService;
    @BeforeEach void preparePublishedDemo() {
        appJdbc.update("DELETE FROM source_selection");
        appJdbc.update("DELETE FROM release_review_item"); appJdbc.update("DELETE FROM release_review"); appJdbc.update("DELETE FROM measurement_visibility"); appJdbc.update("DELETE FROM privacy_release");
        appJdbc.update("DELETE FROM population_histogram");
        appJdbc.update("DELETE FROM demo_population_summary");
        appJdbc.update("DELETE FROM privacy_budget");
        releaseService.initialisePolicy("integration-test");
        releaseService.publish(releaseService.generate("integration-test"), "integration-test");
    }
    @Autowired PopulationSummaryRepository repository;
    @Autowired PopulationHistogramRepository histograms;
    @Autowired PopulationSource source;
    @Autowired UserAccountRepository users;
    @Autowired AccountService accounts;
    @Autowired PasswordEncoder passwords;
    @Autowired JdbcTemplate appJdbc;
    @Value("${local.server.port}") int port;

    @Test
    void readsSeparateSourceAndReusesOneSummaryWhileComparisonUsesSourceScore() throws Exception {
        var first = summaries.readSummary();
        assertEquals("source:test-v1", first.getDatasetVersion());
        assertEquals(500, first.getPopulationSize());
        assertEquals(source.load().fingerprint(), first.getSourceFingerprint());
        assertEquals(first.getId(), releaseService.generate("integration-test"));
        assertEquals(1, repository.count());
        assertEquals(1, histograms.count());
        var savedCounts = histograms.findById(first.getId()).orElseThrow().histogram().counts();
        releaseService.generate("integration-test");
        assertEquals(savedCounts, histograms.findById(first.getId()).orElseThrow().histogram().counts());
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/comparison/me")).GET().build();
        var client = signedInClient();
        var response = client.send(request, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        assertEquals(response.body(), client.send(request, HttpResponse.BodyHandlers.ofString()).body());
        var json = JsonPath.parse(response.body());
        assertEquals(72.0, json.read("$.participantScore", Double.class));
        assertEquals(first.getProtectedMean(), json.read("$.protectedPopulationMean", Double.class));
        assertEquals(histograms.findById(first.getId()).orElseThrow().histogram().percentile(72),
                json.read("$.approximatePercentile", Double.class));
        assertEquals(1.0, json.read("$.histogramEpsilon", Double.class));
        assertEquals(2.0, json.read("$.combinedEpsilon", Double.class));
        assertFalse(response.body().contains("sourceFingerprint"));
        assertFalse(response.body().contains("measurements"));
        assertFalse(response.body().contains("protectedCounts"));
        assertEquals(500, raw.queryForObject("SELECT count(*) FROM synthetic_source.participant_measurements", Integer.class));
    }

    @Test
    void removedDemoRoutesAndParticipantRecordsAreNotPublic() throws Exception {
        var client = HttpClient.newHttpClient();
        for (String path : new String[] {"/api/demo/comparison", "/api/comparison/me", "/api/demo/private-mean", "/api/demo/saved-mean", "/api/participants/me"}) {
            var response = client.send(HttpRequest.newBuilder(
                    URI.create("http://127.0.0.1:" + port + path)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(401, response.statusCode(), path);
        }
    }

    @Test
    void changedSnapshotIsRejectedWithoutCreatingAnotherRelease() throws Exception {
        var first = summaries.readSummary();
        try {
            raw.update("UPDATE synthetic_source.participant_measurements SET measurement_value=73 WHERE participant_id='demo-003'");
            assertThrows(ResponseStatusException.class, () -> releaseService.generate("integration-test"));
            var client = signedInClient();
            var response = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/comparison/me")).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(409, response.statusCode());
            assertEquals(1, repository.count());
            assertEquals(first.getProtectedMean(), repository.findById(first.getId()).orElseThrow().getProtectedMean());
        } finally {
            raw.update("UPDATE synthetic_source.participant_measurements SET measurement_value=72 WHERE participant_id='demo-003'");
        }
    }

    @Test
    void missingOrNonSyntheticSourcesFailClosed() {
        try {
            raw.update("UPDATE synthetic_source.dataset_snapshots SET expected_participant_count=501");
            assertThrows(IllegalStateException.class, source::load);
            raw.update("UPDATE synthetic_source.dataset_snapshots SET expected_participant_count=500, synthetic=FALSE");
            assertThrows(IllegalStateException.class, source::load);
            raw.update("UPDATE synthetic_source.dataset_snapshots SET synthetic=TRUE");
            raw.update("UPDATE synthetic_source.participant_measurements SET measurement_value=NULL WHERE participant_id='demo-003'");
            assertThrows(IllegalStateException.class, source::load);
        } finally {
            raw.update("UPDATE synthetic_source.dataset_snapshots SET expected_participant_count=500, synthetic=TRUE");
            raw.update("UPDATE synthetic_source.participant_measurements SET measurement_value=72 WHERE participant_id='demo-003'");
        }
    }

    @Test void snapshotSelectionKeepsPublishedComparisonUntilNewPublication() throws Exception {
        raw.update("INSERT INTO synthetic_source.dataset_snapshots VALUES ('test-v2','simulated-score',500,TRUE),('invalid-v2','simulated-score',2,TRUE),('real-v2','simulated-score',1,FALSE),('other-v2','other-measure',1,TRUE)");
        raw.update("INSERT INTO synthetic_source.participant_measurements SELECT 'test-v2',participant_id,CASE WHEN participant_id='demo-003' THEN 22 ELSE measurement_value END FROM synthetic_source.participant_measurements WHERE snapshot_id='test-v1'");
        try {
            var admin=UserAccount.administrator("snapshot-admin",passwords.encode(PERMANENT),java.time.Instant.now().plusSeconds(3600));
            admin.changePassword(passwords.encode(PERMANENT));users.save(admin);
            Browser browser=new Browser();assertEquals(204,browser.login("snapshot-admin",PERMANENT).statusCode());
            var client=signedInClient();var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/comparison/me")).GET().build();
            var initial=summaries.readSummary();
            assertEquals(200,browser.get("/api/admin/snapshots").statusCode());
            assertFalse(browser.get("/api/admin/snapshots").body().contains("measurement_value"));
            String selected="{\"id\":\"test-v2\",\"expectedVersion\":\"source:test-v1\"}";
            assertEquals(403,browser.post("/api/admin/snapshots/select",selected,false,"application/json").statusCode());
            for(String id:java.util.List.of("missing","invalid-v2","real-v2","other-v2"))
                assertEquals(409,browser.post("/api/admin/snapshots/select",selected.replace("test-v2",id),true,"application/json").statusCode());
            assertEquals("source:test-v1",source.load().version());
            assertEquals(200,browser.post("/api/admin/snapshots/validate","{\"id\":\"test-v2\"}",true,"application/json").statusCode());
            assertEquals("source:test-v1",source.load().version()); // Validation is read-only.
            assertEquals(200,browser.post("/api/admin/snapshots/select",selected,true,"application/json").statusCode());
            assertEquals("test-v2",appJdbc.queryForObject("SELECT snapshot_id FROM source_selection",String.class));
            assertEquals("snapshot-admin",appJdbc.queryForObject("SELECT selected_by FROM source_selection",String.class));
            assertEquals("source:test-v2",source.load().version());
            assertEquals(2,releaseService.status().spent().intValueExact());
            assertEquals(409,browser.post("/api/admin/snapshots/select",selected,true,"application/json").statusCode());
            var overview=JsonPath.parse(browser.get("/api/admin/overview").body());
            assertEquals("source:test-v2",overview.read("$.datasetVersion",String.class));
            assertEquals("source:test-v1",overview.read("$.publishedComparison.datasetVersion",String.class));
            String stalePlan="{\"datasetVersion\":\"source:test-v1\",\"definitionSignature\":\""+overview.read("$.definitionSignature",String.class)+"\"}";
            assertEquals(409,browser.post("/api/admin/releases/generate",stalePlan,true,"application/json").statusCode());
            assertEquals(initial.getId(),summaries.readSummary().getId());
            assertEquals(72.0,JsonPath.parse(client.send(request,HttpResponse.BodyHandlers.ofString()).body()).read("$.participantScore",Double.class));
            Long draft=releaseService.generate("snapshot-admin");
            assertEquals(initial.getId(),summaries.readSummary().getId());
            assertEquals(72.0,summaries.readComparison("demo-003").participantScore());
            releaseService.publish(draft,"snapshot-admin");
            assertEquals(draft,summaries.readSummary().getId());
            assertEquals(22.0,JsonPath.parse(client.send(request,HttpResponse.BodyHandlers.ofString()).body()).read("$.participantScore",Double.class));
            assertEquals(4,releaseService.status().spent().intValueExact());
            assertEquals(200,browser.post("/api/admin/snapshots/select","{\"id\":\"test-v1\",\"expectedVersion\":\"source:test-v2\"}",true,"application/json").statusCode());
            releaseService.publish(initial.getId(),"retry");
            assertEquals(draft,summaries.readSummary().getId()); // Repeating an old publish does not roll back the active release.
            raw.update("UPDATE synthetic_source.participant_measurements SET measurement_value=23 WHERE snapshot_id='test-v2' AND participant_id='demo-003'");
            assertEquals(409,client.send(request,HttpResponse.BodyHandlers.ofString()).statusCode());
        } finally {
            raw.update("DELETE FROM synthetic_source.participant_measurements WHERE snapshot_id='test-v2'");
            raw.update("DELETE FROM synthetic_source.dataset_snapshots WHERE snapshot_id IN ('test-v2','invalid-v2','real-v2','other-v2')");
        }
    }

    private static final String TEMP = "Temporary-test-password-739";
    private static final String PERMANENT = "Permanent-test-password-824";

    private HttpClient signedInClient() throws Exception {
        // Each test browser has a real persisted mapping and active password.
        // Existing source participant IDs are unique per account, so reuse a single reader account.
        var existing = users.findByUsername("shared-reader");
        if (existing.isEmpty()) {
            UserAccount user = new UserAccount("shared-reader", "demo-003", passwords.encode(TEMP), java.time.Instant.now().plusSeconds(3600));
            user.changePassword(passwords.encode(PERMANENT));
            users.save(user);
        }
        Browser browser = new Browser();
        assertEquals(204, browser.login("shared-reader", PERMANENT).statusCode());
        return browser.client;
    }

    private class Browser {
        final java.net.CookieManager cookies = new java.net.CookieManager(null, java.net.CookiePolicy.ACCEPT_ALL);
        final HttpClient client = HttpClient.newBuilder().cookieHandler(cookies).build();
        HttpResponse<String> get(String path) throws Exception {
            return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
        }
        HttpResponse<String> post(String path, String body, boolean csrf, String contentType) throws Exception {
            var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                    .header("Content-Type", contentType);
            if (csrf) {
                var token = JsonPath.parse(get("/api/auth/csrf").body());
                builder.header(token.read("$.headerName", String.class), token.read("$.token", String.class));
            }
            return client.send(builder.POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        }
        HttpResponse<String> login(String username, String password) throws Exception {
            return post("/api/auth/login", "username=" + username + "&password=" + password, true,
                    "application/x-www-form-urlencoded");
        }
        HttpResponse<String> change(String current, String next, boolean csrf) throws Exception {
            return post("/api/auth/password", "{\"currentPassword\":\"" + current + "\",\"newPassword\":\"" + next + "\"}",
                    csrf, "application/json");
        }
    }

    @Test
    void temporaryLoginRequiresPasswordChangeAndUsesOnlyAccountMapping() throws Exception {
        accounts.createAccount("first-login", "demo-004", TEMP);
        var stored = users.findByUsername("first-login").orElseThrow();
        assertNotEquals(TEMP, stored.getPasswordHash());
        assertTrue(passwords.matches(TEMP, stored.getPasswordHash()));
        Browser first = new Browser();
        assertEquals(401, first.get("/api/comparison/me").statusCode());
        assertEquals(403, first.post("/api/auth/login", "username=first-login&password=" + TEMP, false,
                "application/x-www-form-urlencoded").statusCode());
        assertEquals(401, first.login("first-login", "incorrect-password").statusCode());
        first.get("/api/auth/csrf");
        String oldSession = first.cookies.getCookieStore().getCookies().stream()
                .filter(cookie -> cookie.getName().equals("JSESSIONID")).findFirst().orElseThrow().getValue();
        assertEquals(204, first.login("first-login", TEMP).statusCode());
        String newSession = first.cookies.getCookieStore().getCookies().stream()
                .filter(cookie -> cookie.getName().equals("JSESSIONID")).findFirst().orElseThrow().getValue();
        assertNotEquals(oldSession, newSession);
        assertTrue(JsonPath.parse(first.get("/api/auth/me").body()).read("$.mustChangePassword", Boolean.class));
        assertEquals(403, first.get("/api/comparison/me").statusCode());
        Browser second = new Browser();
        assertEquals(204, second.login("first-login", TEMP).statusCode());
        assertEquals(403, first.change(TEMP, PERMANENT, false).statusCode());
        assertEquals(400, first.change("incorrect-password", PERMANENT, true).statusCode());
        assertEquals(400, first.change(TEMP, "short", true).statusCode());
        assertEquals(400, first.change(TEMP, TEMP, true).statusCode());
        assertEquals(204, first.change(TEMP, PERMANENT, true).statusCode());
        assertEquals(401, first.get("/api/auth/me").statusCode());
        assertEquals(401, second.get("/api/auth/me").statusCode());
        assertEquals(401, first.login("first-login", TEMP).statusCode());
        assertEquals(204, first.login("first-login", PERMANENT).statusCode());
        assertFalse(JsonPath.parse(first.get("/api/auth/me").body()).read("$.mustChangePassword", Boolean.class));
        var comparison = first.get("/api/comparison/me?participantId=demo-003");
        assertEquals(200, comparison.statusCode());
        assertEquals(37.0, JsonPath.parse(comparison.body()).read("$.participantScore", Double.class));
        assertEquals(summaries.readSummary().getProtectedMean(),
                JsonPath.parse(comparison.body()).read("$.protectedPopulationMean", Double.class));
        assertEquals(1, repository.count());
        assertEquals(403, first.get("/api/demo/comparison").statusCode());
        assertEquals(403, first.post("/api/auth/logout", "{}", false, "application/json").statusCode());
        assertEquals(204, first.post("/api/auth/logout", "{}", true, "application/json").statusCode());
        assertEquals(401, first.get("/api/comparison/me").statusCode());
    }

    @Test
    void expiredDisabledAndInvalidAccountsCannotAccessData() throws Exception {
        accounts.createAccount("expired-login", "demo-005", TEMP);
        appJdbc.update("UPDATE app_user SET temporary_password_expires_at=? WHERE username=?",
                java.sql.Timestamp.from(java.time.Instant.now().minusSeconds(60)), "expired-login");
        Browser browser = new Browser();
        assertEquals(401, browser.login("expired-login", TEMP).statusCode());
        assertEquals(401, browser.login("unknown-login", TEMP).statusCode());
        assertThrows(IllegalArgumentException.class, () -> accounts.createAccount("expired-login", "demo-006", TEMP));
        assertThrows(IllegalArgumentException.class, () -> accounts.createAccount("duplicate-link", "demo-005", TEMP));
        assertThrows(IllegalStateException.class, () -> accounts.createAccount("missing-link", "does-not-exist", TEMP));
        assertTrue(users.findByUsername("missing-link").isEmpty());
        accounts.createAccount("disabled-login", "demo-007", TEMP);
        assertEquals(204, browser.login("disabled-login", TEMP).statusCode());
        appJdbc.update("UPDATE app_user SET enabled=FALSE WHERE username='disabled-login'");
        assertEquals(401, browser.get("/api/auth/me").statusCode());
        assertEquals(401, browser.change(TEMP, PERMANENT, true).statusCode());
        assertEquals(401, new Browser().login("disabled-login", TEMP).statusCode());
    }

    @Test
    void administratorResetRevokesActiveSessionsAndRestoresMandatoryChange() throws Exception {
        accounts.createAccount("reset-login", "demo-008", TEMP);
        Browser browser = new Browser();
        assertEquals(204, browser.login("reset-login", TEMP).statusCode());
        assertEquals(204, browser.change(TEMP, PERMANENT, true).statusCode());
        assertEquals(204, browser.login("reset-login", PERMANENT).statusCode());
        accounts.resetTemporaryPassword("reset-login", TEMP);
        assertEquals(401, browser.get("/api/comparison/me").statusCode());
        assertEquals(401, browser.login("reset-login", PERMANENT).statusCode());
        assertEquals(204, browser.login("reset-login", TEMP).statusCode());
        assertEquals(403, browser.get("/api/comparison/me").statusCode());
        assertTrue(users.findByUsername("reset-login").orElseThrow().isMustChangePassword());
    }

    @Test
    void administratorCommandRunsWithoutWebServerOrPopulationRelease() {
        try (var context = new org.springframework.boot.builder.SpringApplicationBuilder(
                com.example.participant_privacy.ParticipantPrivacyApplication.class)
                .web(org.springframework.boot.WebApplicationType.NONE)
                .profiles("source-demo", "provision-account")
                .run("--spring.datasource.url=jdbc:h2:mem:provision-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
                        "--spring.datasource.username=sa", "--spring.datasource.password=",
                        "--spring.datasource.driver-class-name=org.h2.Driver", "--spring.jpa.hibernate.ddl-auto=create-drop",
                        "--source.datasource.url=" + SOURCE_URL, "--source.datasource.username=sa", "--source.datasource.password=",
                        "--source.snapshot-id=test-v1", "--PROVISION_USERNAME=command-login",
                        "--PROVISION_PARTICIPANT_ID=demo-009", "--PROVISION_TEMP_PASSWORD=" + TEMP)) {
            assertTrue(context.getBean(UserAccountRepository.class).findByUsername("command-login").isPresent());
            assertEquals(0, context.getBean(PopulationSummaryRepository.class).count());
            assertFalse(context.containsBean("securityFilterChain"));
        }
    }
}


