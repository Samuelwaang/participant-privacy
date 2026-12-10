package com.example.participant_privacy.admin;
import com.example.participant_privacy.auth.*;
import com.example.participant_privacy.release.*;
import com.example.participant_privacy.source.*;
import com.jayway.jsonpath.JsonPath;
import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
 "security.auth-attempts-per-minute=1000", "spring.datasource.url=jdbc:h2:mem:admin-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
 "spring.datasource.username=sa", "spring.datasource.password=", "spring.datasource.driver-class-name=org.h2.Driver",
 "spring.jpa.hibernate.ddl-auto=create-drop", "source.snapshot-id=admin-test" })
@ActiveProfiles("source-demo")
class AdminIntegrationTests {
 @Autowired AccountService accounts;
 @Autowired UserAccountRepository users;
 @Autowired PasswordEncoder passwords;
 @Autowired JdbcTemplate jdbc;
 @Autowired MeasurementDefinition definition;
 @MockitoBean PopulationSource source;
 @Value("${local.server.port}") int port;
 static final String TEMP="Temporary-admin-test-891";
 static final String PERMANENT="Permanent-admin-test-892";
 @BeforeEach void setup() {
   jdbc.update("DELETE FROM source_selection"); jdbc.update("DELETE FROM measurement_revision"); jdbc.update("DELETE FROM release_review_item"); jdbc.update("DELETE FROM release_review"); jdbc.update("DELETE FROM measurement_visibility"); jdbc.update("DELETE FROM privacy_release"); jdbc.update("DELETE FROM population_histogram");
   jdbc.update("DELETE FROM demo_population_summary"); jdbc.update("DELETE FROM privacy_budget"); jdbc.update("DELETE FROM app_user");
   when(source.load()).thenReturn(new PopulationSnapshot("simulated-score","source:admin-test",java.util.List.of(
      new PopulationSnapshot.Measurement("p1",25),new PopulationSnapshot.Measurement("p2",75))));
   when(source.participantExists(anyString())).thenCallRealMethod();
   accounts.createAdministrator("admin-test",TEMP);
        when(source.loadVersion(anyString())).thenCallRealMethod();
   var admin=users.findByUsername("admin-test").orElseThrow();admin.changePassword(passwords.encode(PERMANENT));users.save(admin);
   accounts.createAccount("participant-test","p1",TEMP);
   var participant=users.findByUsername("participant-test").orElseThrow();participant.changePassword(passwords.encode(PERMANENT));users.save(participant);
 }
 Browser admin() throws Exception { Browser b=new Browser();assertEquals(204,b.login("admin-test",PERMANENT).statusCode());return b; }
 HttpResponse<String> post(Browser b,String path,String body) throws Exception { return b.post("/api/admin/"+path,body,true,"application/json"); }
 String plan() { return "{\"datasetVersion\":\"source:admin-test\",\"definitionSignature\":\""+definition.signature()+"\"}"; }
 @Test void onlyPermanentAdministratorsCanAccessEveryOperation() throws Exception {
   assertEquals(401,new Browser().get("/api/admin/overview").statusCode());
   Browser participant=new Browser();participant.login("participant-test",PERMANENT);
   for(String path:java.util.List.of("overview","diagnostics","snapshots","measurements")) assertEquals(403,participant.get("/api/admin/"+path).statusCode());
   for(String path:java.util.List.of("workflow/review","workflow/generate","workflow/publish","measurements/visibility","snapshots/select","snapshots/validate","measurement","policy","releases/generate","releases/1/publish","releases/adopt-legacy"))
      assertEquals(403,post(participant,path,"{}").statusCode());
   accounts.createAdministrator("temporary-admin",TEMP);
   Browser temporary=new Browser();assertEquals(204,temporary.login("temporary-admin",TEMP).statusCode());
   assertEquals(403,temporary.get("/api/admin/overview").statusCode());
   assertEquals(204,temporary.change(TEMP,PERMANENT,true).statusCode());
   assertEquals(204,temporary.login("temporary-admin",PERMANENT).statusCode());
   assertEquals(200,temporary.get("/api/admin/overview").statusCode());
   assertEquals(403,temporary.get("/api/comparison/me").statusCode());
   assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM privacy_budget",Integer.class));
 }
 @Test void policyIsValidatedCsrfProtectedAndCannotBeReset() throws Exception {
   Browser b=admin();String policy="{\"totalEpsilon\":4,\"historicalEpsilon\":1}";
   assertEquals(403,b.post("/api/admin/policy",policy,false,"application/json").statusCode());
   assertEquals(400,post(b,"policy","{\"totalEpsilon\":-1,\"historicalEpsilon\":0}").statusCode());
   assertEquals(200,post(b,"policy",policy).statusCode());
   assertEquals(200,post(b,"policy",policy).statusCode());
   assertEquals(409,post(b,"policy","{\"totalEpsilon\":6,\"historicalEpsilon\":0}").statusCode());
   assertEquals(4,jdbc.queryForObject("SELECT total_epsilon FROM privacy_budget",Integer.class));
   assertEquals(1,jdbc.queryForObject("SELECT spent_epsilon FROM privacy_budget",Integer.class));
 }
 @Test void generationAndPublicationReuseSavedNoiseAndRecordAuthenticatedActor() throws Exception {
   Browser b=admin();assertEquals(200,post(b,"policy","{\"totalEpsilon\":2,\"historicalEpsilon\":0}").statusCode());
   Browser participant=new Browser();participant.login("participant-test",PERMANENT);
   assertEquals(503,participant.get("/api/comparison/me").statusCode());
   assertEquals(409,post(b,"releases/generate",plan().replace("source:admin-test","source:stale")).statusCode());
   assertEquals(0,jdbc.queryForObject("SELECT spent_epsilon FROM privacy_budget",Integer.class));
   var generated=post(b,"releases/generate",plan());assertEquals(200,generated.statusCode(),generated.body());
   long id=JsonPath.parse(generated.body()).read("$.releaseId",Long.class);
   assertEquals(503,participant.get("/api/comparison/me").statusCode());
   var detail=b.get("/api/admin/releases/"+id+"/saved");assertEquals(200,detail.statusCode());
   assertEquals("BOTH",JsonPath.parse(detail.body()).read("$.statistics",String.class));
   assertFalse(detail.body().contains("protectedMean"));assertFalse(detail.body().contains("fingerprint"));
   assertEquals(403,participant.get("/api/admin/releases/"+id+"/saved").statusCode());
   assertEquals(403,b.post("/api/admin/releases/"+id+"/saved/publish","{}",false,"application/json").statusCode());
   assertEquals(403,post(participant,"releases/"+id+"/saved/publish","{}").statusCode());
   assertEquals(200,post(b,"releases/"+id+"/saved/publish","{}").statusCode());
   String counts=jdbc.queryForObject("SELECT protected_counts FROM population_histogram",String.class);
   assertEquals(200,post(b,"releases/generate",plan()).statusCode());
   assertEquals(200,post(b,"releases/"+id+"/publish","{}").statusCode());
   assertEquals(200,post(b,"releases/"+id+"/publish","{}").statusCode());
   assertEquals(200,participant.get("/api/comparison/me").statusCode());
   assertEquals(counts,jdbc.queryForObject("SELECT protected_counts FROM population_histogram",String.class));
   assertEquals(2,jdbc.queryForObject("SELECT spent_epsilon FROM privacy_budget",Integer.class));
   assertEquals("admin-test",jdbc.queryForObject("SELECT generated_by FROM privacy_release",String.class));
   assertEquals("admin-test",jdbc.queryForObject("SELECT published_by FROM privacy_release",String.class));
   String overview=b.get("/api/admin/overview").body();
   assertFalse(overview.contains("protectedMean"));assertFalse(overview.contains("protectedCounts"));assertFalse(overview.contains("passwordHash"));
   assertEquals(200,b.get("/api/admin/diagnostics").statusCode());
 }
 @Test void disabledDemotedAndResetAccountsLoseAccessImmediately() throws Exception {
   Browser b=admin();jdbc.update("UPDATE app_user SET enabled=FALSE WHERE username='admin-test'");
   assertEquals(401,b.get("/api/admin/overview").statusCode());
   jdbc.update("UPDATE app_user SET enabled=TRUE,account_role='PARTICIPANT',participant_id='p2' WHERE username='admin-test'");
   assertEquals(403,b.get("/api/admin/overview").statusCode());
   assertEquals(403,post(b,"policy","{\"totalEpsilon\":2,\"historicalEpsilon\":0}").statusCode());
   jdbc.update("UPDATE app_user SET account_role='ADMIN',participant_id=NULL WHERE username='admin-test'");
   accounts.resetTemporaryPassword("admin-test",TEMP);
   assertEquals(401,b.get("/api/admin/overview").statusCode());
 }
 @Test void editableDefinitionsAreVersionedValidatedAndAppliedOnlyToNewReleases() throws Exception {
   Browser b=admin();post(b,"policy","{\"totalEpsilon\":8,\"historicalEpsilon\":0}");
   var generated=post(b,"releases/generate",plan());
   long id=JsonPath.parse(generated.body()).read("$.releaseId",Long.class);
   post(b,"releases/"+id+"/publish","{}");
   String counts=jdbc.queryForObject("SELECT protected_counts FROM population_histogram",String.class);
   String settings="{\"expectedSignature\":\""+definition.signature()+"\",\"measurement\":{\"id\":\"simulated-score\",\"label\":\"Revised demo\",\"units\":\"test points\",\"lowerBound\":0,\"upperBound\":80,\"binBoundaries\":[0,20,80],\"meanEpsilon\":0.5,\"histogramEpsilon\":0.25}}";
   assertEquals(403,b.post("/api/admin/measurement",settings,false,"application/json").statusCode());
   assertEquals(400,post(b,"measurement",settings.replace("[0,20,80]","[0,80,20]")).statusCode());
   assertEquals(400,post(b,"measurement",settings.replace("\"meanEpsilon\":0.5","\"meanEpsilon\":0")).statusCode());
   assertEquals(400,post(b,"measurement",settings.replace("\"id\":\"simulated-score\"","\"id\":\"other\"")).statusCode());
   assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM measurement_revision",Integer.class));
   var saved=post(b,"measurement",settings);assertEquals(200,saved.statusCode(),saved.body());
   assertEquals(409,post(b,"measurement",settings).statusCode());
   assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM measurement_revision",Integer.class));
   assertEquals("admin-test",jdbc.queryForObject("SELECT edited_by FROM measurement_revision",String.class));
   assertEquals(2,jdbc.queryForObject("SELECT spent_epsilon FROM privacy_budget",Integer.class));
   var overview=JsonPath.parse(b.get("/api/admin/overview").body());
   String signature=overview.read("$.definitionSignature",String.class);
   assertEquals("Revised demo",overview.read("$.measurement.label",String.class));
   assertEquals("admin-test",overview.read("$.budget.releases[0].generatedBy",String.class));
   String publishedAt=overview.read("$.budget.releases[0].publishedAt",String.class);assertNotNull(publishedAt);
   post(b,"releases/"+id+"/publish","{}");
   assertEquals(publishedAt,JsonPath.parse(b.get("/api/admin/overview").body()).read("$.budget.releases[0].publishedAt",String.class));
   assertEquals(409,post(b,"releases/generate",plan()).statusCode());
   assertEquals(409,post(b,"releases/generate",plan().replace(definition.signature(),signature)).statusCode());
   assertEquals(counts,jdbc.queryForObject("SELECT protected_counts FROM population_histogram",String.class));
   assertEquals(definition.signature(),jdbc.queryForObject("SELECT definition FROM privacy_release",String.class));
   when(source.load()).thenReturn(new PopulationSnapshot("simulated-score","source:next",java.util.List.of(
      new PopulationSnapshot.Measurement("p1",25),new PopulationSnapshot.Measurement("p2",75))));
   var next=post(b,"releases/generate",plan().replace(definition.signature(),signature).replace("source:admin-test","source:next"));
   assertEquals(200,next.statusCode(),next.body());
   assertEquals(2.75,jdbc.queryForObject("SELECT spent_epsilon FROM privacy_budget",Double.class));
   assertEquals(80,jdbc.queryForObject("SELECT upper_bound FROM demo_population_summary WHERE dataset_version='source:next'",Integer.class));
 }
 @Test void participantAccountCreationValidatesMappingAndReturnsOnlyOneTimePassword() throws Exception {
   Browser b=admin();String request="{\"username\":\"new-participant\",\"participantId\":\"p2\"}";
   assertEquals(403,b.post("/api/admin/accounts",request,false,"application/json").statusCode());
   assertEquals(400,post(b,"accounts",request.replace("new-participant","x")).statusCode());
   assertEquals(409,post(b,"accounts",request.replace("p2","missing")).statusCode());
   var created=post(b,"accounts",request);assertEquals(201,created.statusCode(),created.body());
   assertTrue(created.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
   String temporary=JsonPath.parse(created.body()).read("$.temporaryPassword",String.class);
   assertTrue(temporary.length()>=24);
   var stored=users.findByUsername("new-participant").orElseThrow();
   assertEquals(UserAccount.Role.PARTICIPANT,stored.getRole());assertTrue(passwords.matches(temporary,stored.getPasswordHash()));
   assertNotEquals(temporary,stored.getPasswordHash());assertTrue(stored.isMustChangePassword());
   assertEquals(400,post(b,"accounts",request).statusCode());
   assertEquals(400,post(b,"accounts",request.replace("new-participant","another-participant")).statusCode());
   var listing=b.get("/api/admin/accounts?search=new-participant");assertEquals(200,listing.statusCode());
   assertFalse(listing.body().contains(temporary));assertFalse(listing.body().contains("passwordHash"));assertFalse(listing.body().contains("credentialVersion"));
   assertEquals(1,JsonPath.parse(listing.body()).read("$.totalAccounts",Integer.class));
   assertFalse(b.get("/api/admin/accounts").body().contains("admin-test"));
   Browser participant=new Browser();assertEquals(204,participant.login("new-participant",temporary).statusCode());
   assertEquals(403,participant.get("/api/comparison/me").statusCode());
   assertEquals(204,participant.change(temporary,PERMANENT,true).statusCode());
   assertEquals(401,participant.login("new-participant",temporary).statusCode());
 }
 long accountVersion(long id) { return jdbc.queryForObject("SELECT row_version FROM app_user WHERE id=?",Long.class,id); }
 @Test void adminAccountControlsRevokeSessionsWithoutTouchingPrivacyBudget() throws Exception {
   Browser b=admin();Browser participant=new Browser();participant.login("participant-test",PERMANENT);
   long id=users.findByUsername("participant-test").orElseThrow().getId();
   String path="accounts/"+id;
   long version=accountVersion(id);
   assertEquals(200,post(b,path+"/access","{\"version\":"+version+",\"action\":\"revoke-sessions\"}").statusCode());
   assertEquals(401,participant.get("/api/auth/me").statusCode());
   assertEquals(409,post(b,path+"/reset-password","{\"version\":"+version+"}").statusCode());
   assertEquals(204,participant.login("participant-test",PERMANENT).statusCode());
   assertEquals(200,post(b,path+"/access","{\"version\":"+accountVersion(id)+",\"action\":\"disable\"}").statusCode());
   assertEquals(401,participant.get("/api/auth/me").statusCode());assertEquals(401,new Browser().login("participant-test",PERMANENT).statusCode());
   assertEquals(409,post(b,path+"/reset-password","{\"version\":"+accountVersion(id)+"}").statusCode());
   assertEquals(200,post(b,path+"/access","{\"version\":"+accountVersion(id)+",\"action\":\"enable\"}").statusCode());
   assertEquals(401,participant.get("/api/auth/me").statusCode()); // enabling must not resurrect old sessions
   assertEquals(204,participant.login("participant-test",PERMANENT).statusCode());
   var reset=post(b,path+"/reset-password","{\"version\":"+accountVersion(id)+"}");assertEquals(200,reset.statusCode(),reset.body());
   String temporary=JsonPath.parse(reset.body()).read("$.temporaryPassword",String.class);
   assertEquals(401,participant.get("/api/auth/me").statusCode());assertEquals(401,new Browser().login("participant-test",PERMANENT).statusCode());
   Browser fresh=new Browser();assertEquals(204,fresh.login("participant-test",temporary).statusCode());
   assertEquals(403,fresh.get("/api/comparison/me").statusCode());
   jdbc.update("UPDATE app_user SET temporary_password_expires_at=? WHERE id=?",java.sql.Timestamp.from(java.time.Instant.now().minusSeconds(1)),id);
   assertEquals("TEMPORARY_PASSWORD_EXPIRED",JsonPath.parse(b.get("/api/admin/accounts").body()).read("$.accounts[0].status",String.class));
   assertEquals(401,fresh.get("/api/auth/me").statusCode());
   assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM privacy_budget",Integer.class));
   assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM privacy_release",Integer.class));
 }
 @Test void accountEndpointsRejectParticipantsAndCannotManageAdministrators() throws Exception {
   Browser participant=new Browser();participant.login("participant-test",PERMANENT);
   assertEquals(401,new Browser().get("/api/admin/accounts").statusCode());
   assertEquals(403,participant.get("/api/admin/accounts").statusCode());
   for(String path:java.util.List.of("accounts","accounts/1/reset-password","accounts/1/access"))
       assertEquals(403,post(participant,path,"{}").statusCode());
   Browser b=admin();long adminId=users.findByUsername("admin-test").orElseThrow().getId();
   assertEquals(404,post(b,"accounts/"+adminId+"/reset-password","{\"version\":"+accountVersion(adminId)+"}").statusCode());
   assertEquals(404,post(b,"accounts/"+adminId+"/access","{\"version\":"+accountVersion(adminId)+",\"action\":\"disable\"}").statusCode());
   long participantId=users.findByUsername("participant-test").orElseThrow().getId();
   assertEquals(403,b.post("/api/admin/accounts/"+participantId+"/access","{\"action\":\"disable\",\"version\":"+accountVersion(participantId)+"}",false,"application/json").statusCode());
   assertEquals(409,post(b,"accounts/"+participantId+"/reset-password","{}").statusCode());
   jdbc.update("UPDATE app_user SET enabled=FALSE WHERE id=?",adminId);
   assertEquals(401,b.get("/api/admin/accounts").statusCode());
   assertEquals(401,post(b,"accounts","{\"username\":\"forbidden\",\"participantId\":\"p2\"}").statusCode());
 }
 @org.junit.jupiter.params.ParameterizedTest
 @org.junit.jupiter.params.provider.ValueSource(strings={"MEAN","PERCENTILE","BOTH"})
 void selectedStatisticsArePersistedChargedAndExposedCorrectly(String mode) throws Exception {
   Browser b=admin();post(b,"policy","{\"totalEpsilon\":4,\"historicalEpsilon\":0}");
   String request="""
     {"expectedSignature":"%s","measurement":{"id":"simulated-score","label":"Demo","units":"points","lowerBound":0,"upperBound":100,"binBoundaries":[0,50,100],"meanEpsilon":0.5,"histogramEpsilon":0.25,"statistics":"%s"}}
     """.formatted(definition.signature(),mode);
   assertEquals(400,post(b,"measurement",request.replace(mode,"INVALID")).statusCode());
   var saved=post(b,"measurement",request);assertEquals(200,saved.statusCode(),saved.body());
   var review=post(b,"workflow/review","{\"measurements\":[\"simulated-score\"]}");assertEquals(200,review.statusCode(),review.body());
   String token=JsonPath.parse(review.body()).read("$.token",String.class);
   String body="{\"token\":\""+token+"\"}";
   var generated=post(b,"workflow/generate",body);assertEquals(200,generated.statusCode(),generated.body());
   assertEquals(200,post(b,"workflow/publish",body).statusCode());
   Browser participant=new Browser();participant.login("participant-test",PERMANENT);
   var response=participant.get("/api/comparison/me");assertEquals(200,response.statusCode(),response.body());
   var json=JsonPath.parse(response.body());assertEquals(mode,json.read("$.statistics",String.class));
   if(mode.equals("PERCENTILE")) { assertNull(json.read("$.protectedPopulationMean"));assertNull(json.read("$.difference")); }
   else { assertNotNull(json.read("$.protectedPopulationMean"));assertNotNull(json.read("$.difference")); }
   if(mode.equals("MEAN")) assertNull(json.read("$.approximatePercentile"));
   else assertNotNull(json.read("$.approximatePercentile"));
   double expected=mode.equals("MEAN")?0.5:mode.equals("PERCENTILE")?0.25:0.75;
   assertEquals(expected,jdbc.queryForObject("SELECT spent_epsilon FROM privacy_budget",Double.class));
   assertEquals(mode.equals("MEAN")?0:1,jdbc.queryForObject("SELECT count(*) FROM population_histogram",Integer.class));
 }
 @Test void twoMeasurementHttpWorkflowAndParticipantVisibility() throws Exception {
   Browser b=admin();post(b,"policy","{\"totalEpsilon\":4,\"historicalEpsilon\":0}");
   var second=new PopulationSnapshot("second-score","source:second-v1",java.util.List.of(new PopulationSnapshot.Measurement("p1",40),new PopulationSnapshot.Measurement("p2",60)));
   when(source.snapshots()).thenReturn(java.util.List.of(new PopulationSource.SnapshotInfo("second-v1","second-score",2,true,true)));
   when(source.loadMeasurement("second-score")).thenReturn(second);doReturn(second).when(source).loadVersion("source:second-v1");
   String config="{\"expectedSignature\":\"\",\"measurement\":{\"id\":\"second-score\",\"label\":\"Second score\",\"units\":\"points\",\"lowerBound\":0,\"upperBound\":100,\"binBoundaries\":[0,50,100],\"meanEpsilon\":1,\"histogramEpsilon\":1}}";
   assertEquals(200,post(b,"measurement",config).statusCode());
   assertEquals(200,post(b,"snapshots/select","{\"measurement\":\"second-score\",\"id\":\"second-v1\",\"expectedVersion\":null}").statusCode());
   String signature=new MeasurementDefinition("second-score","Second score","points",0,100,java.util.List.of(0.0,50.0,100.0),java.math.BigDecimal.ONE,java.math.BigDecimal.ONE).signature();
   String visibility="{\"measurement\":\"second-score\",\"visible\":true,\"expectedSignature\":\""+signature+"\"}";
   assertEquals(200,post(b,"measurements/visibility",visibility).statusCode());
   Browser participant=new Browser();participant.login("participant-test",PERMANENT);
   assertTrue(participant.get("/api/comparison/measurements").body().contains("second-score"));
   var plan=post(b,"workflow/review","{\"measurements\":[\"simulated-score\",\"second-score\"]}");assertEquals(200,plan.statusCode(),plan.body());
   assertFalse(plan.body().contains("fingerprint"));assertFalse(plan.body().contains("protectedMean"));
   assertEquals(4,JsonPath.parse(plan.body()).read("$.additionalCost",Integer.class));
   String token=JsonPath.parse(plan.body()).read("$.token",String.class);String request="{\"token\":\""+token+"\"}";
   assertEquals(403,b.post("/api/admin/workflow/generate",request,false,"application/json").statusCode());
   assertEquals(200,post(b,"workflow/generate",request).statusCode());assertEquals(200,post(b,"workflow/generate",request).statusCode());
   assertEquals(503,participant.get("/api/comparison/me?measurement=second-score").statusCode());
   assertEquals(200,post(b,"workflow/publish",request).statusCode());
   var comparison=participant.get("/api/comparison/me?measurement=second-score");assertEquals(200,comparison.statusCode(),comparison.body());
   assertEquals(40.0,JsonPath.parse(comparison.body()).read("$.participantScore",Double.class));
   assertEquals(4,jdbc.queryForObject("SELECT spent_epsilon FROM privacy_budget",Integer.class));
   assertEquals(200,post(b,"measurements/visibility",visibility.replace("true","false")).statusCode());
   assertFalse(participant.get("/api/comparison/measurements").body().contains("second-score"));
   assertEquals(404,participant.get("/api/comparison/me?measurement=second-score").statusCode());
   assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM privacy_release",Integer.class));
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

}

