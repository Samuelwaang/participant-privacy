package com.example.participant_privacy.release;

import com.example.participant_privacy.privacy.*;
import com.example.participant_privacy.source.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
    "spring.datasource.url=jdbc:h2:mem:release-workflow;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
    "spring.datasource.username=sa", "spring.datasource.password=", "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.jpa.hibernate.ddl-auto=create-drop", "demo.budget.total-epsilon=4",
    "demo.measurement.bin-boundaries=0,20,50,100", "demo.measurement.units=demo units"
})
@ActiveProfiles("source-demo")
class ReleaseWorkflowTests {
    @Autowired ReleaseService service;
    @Autowired PopulationSummaryService comparisons;
    @Autowired PrivacyBudgetRepository budgets;
    @Autowired PrivacyReleaseRepository releases;
    @Autowired PopulationSummaryRepository summaries;
    @Autowired PopulationHistogramRepository histograms;
    @Autowired MeasurementDefinition definition;
    @Autowired ReleaseReviewRepository reviews;
    @Autowired ReleaseWorkflowService workflow;
    @Autowired MeasurementVisibilityRepository visibility;
    @Autowired MeasurementSettings measurementSettings;
    @Autowired MeasurementRevisionRepository revisions;
    @MockitoBean PopulationSource source;
    @MockitoSpyBean DifferentialPrivacy privacy;

    private PopulationSnapshot snapshot(String version) {
        return new PopulationSnapshot("simulated-score", version,
                List.of(new PopulationSnapshot.Measurement("p1", 25), new PopulationSnapshot.Measurement("p2", 75)));
    }
    @BeforeEach void resetDatabase() {
        reviews.deleteAll(); visibility.deleteAll(); revisions.deleteAll(); releases.deleteAll(); histograms.deleteAll(); summaries.deleteAll(); budgets.deleteAll();
        reset(source, privacy);
        when(source.load()).thenReturn(snapshot("v1"));
        when(source.loadVersion(anyString())).thenCallRealMethod();
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(MeasurementDefinition.Statistics.class)
    void statisticChoiceControlsSamplingCostPublicationAndRecovery(MeasurementDefinition.Statistics mode) {
        service.initialisePolicy("test");
        var selected=new MeasurementDefinition(definition.id(),definition.label(),definition.units(),definition.lowerBound(),definition.upperBound(),
                definition.binBoundaries(),new BigDecimal("0.5"),new BigDecimal("0.25"),mode);
        measurementSettings.save("test",definition.signature(),selected);
        assertEquals(mode,measurementSettings.current().statistics());
        var plan=workflow.review("test",List.of(definition.id()));
        var expected=mode==MeasurementDefinition.Statistics.MEAN?new BigDecimal("0.5"):mode==MeasurementDefinition.Statistics.PERCENTILE?new BigDecimal("0.25"):new BigDecimal("0.75");
        assertEquals(0,expected.compareTo(plan.additionalCost()));
        var generated=workflow.generate("test",plan.token());
        Long id=generated.releaseIds().get(0);
        assertEquals(selected.includesMean(),summaries.findById(id).orElseThrow().getProtectedMean()!=null);
        assertEquals(selected.includesPercentile(),histograms.existsById(id));
        verify(privacy,times(selected.includesMean()?1:0)).privateMean(anyList(),anyDouble(),anyDouble(),anyDouble());
        verify(privacy,times(selected.includesPercentile()?1:0)).privateHistogram(anyList(),anyList(),anyDouble());
        workflow.generate("test",plan.token());
        workflow.publish("test",plan.token());
        var comparison=comparisons.readComparison("p1");
        assertEquals(mode,comparison.summary().getStatistics());
        assertEquals(selected.includesPercentile(),comparison.approximatePercentile()!=null);
        assertEquals(0,expected.compareTo(service.status().spent()));
        // Later settings must not change a recovered release's chosen statistics.
        measurementSettings.save("test",selected.signature(),definition);
        var recovered=workflow.review("test",List.of(definition.id()));
        assertEquals(mode,recovered.items().get(0).measurement().statistics());
        assertEquals(selected.signature(),recovered.items().get(0).measurement().signature());
        assertEquals(0,recovered.additionalCost().signum());
        assertEquals(generated.releaseIds(),workflow.generate("test",recovered.token()).releaseIds());
        workflow.publish("test",recovered.token());
        assertEquals(0,expected.compareTo(service.status().spent()));
    }

    @Test void savedDraftPublishesOriginalSnapshotWithoutPreparationOrNewCharge() {
        service.initialisePolicy("test");
        var original=snapshot("source:original");when(source.load()).thenReturn(original);
        Long id=service.generate("test");
        var metadata=service.inspectSaved(id);
        assertEquals("DRAFT",metadata.state());assertEquals(definition.label(),metadata.label());
        when(source.load()).thenReturn(snapshot("source:new-selection"));
        doReturn(original).when(source).loadVersion("source:original");
        clearInvocations(privacy);
        service.publishSaved(id,"other-admin");
        var published=releases.findById(id).orElseThrow().getPublishedAt();
        service.publishSaved(id,"retry-admin");
        assertEquals(published,releases.findById(id).orElseThrow().getPublishedAt());
        assertEquals("other-admin",releases.findById(id).orElseThrow().getPublishedBy());
        assertEquals(2,service.status().spent().intValueExact());verifyNoInteractions(privacy);
        assertEquals("PUBLISHED",service.inspectSaved(id).state());
    }
    @Test void savedDraftRejectsChangedSourceWithoutPublishing() {
        service.initialisePolicy("test");Long id=service.generate("test");
        when(source.loadVersion("v1")).thenReturn(new PopulationSnapshot("simulated-score","v1",List.of(new PopulationSnapshot.Measurement("p1",99))));
        assertThrows(ResponseStatusException.class,()->service.publishSaved(id,"test"));
        assertFalse(releases.findById(id).orElseThrow().isPublished());
        assertEquals(2,service.status().spent().intValueExact());
    }
    @Test void savedSettingsSurviveReloadAndCannotReplaceAnExistingRelease() {
        service.initialisePolicy("test");
        Long first=service.generate("test");
        var original=summaries.findById(first).orElseThrow();
        var revised=new MeasurementDefinition(definition.id(),"Revised", "units",0,80,List.of(0.0,20.0,80.0),
                new BigDecimal("0.5"),new BigDecimal("0.25"));
        measurementSettings.save("editor",definition.signature(),revised);
        assertEquals(revised.signature(),measurementSettings.current().signature());
        assertEquals(1,revisions.count());
        assertEquals(2,service.status().spent().intValueExact());
        assertThrows(IllegalStateException.class,()->measurementSettings.save("stale-editor",definition.signature(),revised));
        assertThrows(IllegalStateException.class,()->service.generate("test"));
        assertEquals(original.getProtectedMean(),summaries.findById(first).orElseThrow().getProtectedMean());
        when(source.load()).thenReturn(snapshot("v2"));
        Long next=service.generate("test");
        assertEquals(80,summaries.findById(next).orElseThrow().getUpperBound());
        assertEquals(List.of(0.0,20.0,80.0),histograms.findById(next).orElseThrow().histogram().boundaries());
        assertEquals(0,new BigDecimal("2.75").compareTo(service.status().spent()));
        assertEquals(definition.signature(),releases.findById(first).orElseThrow().getDefinition());
    }
    private MeasurementDefinition prepareTwoMeasurements() {
        service.initialisePolicy("test");
        var second=new MeasurementDefinition("second-score","Second demo","points",0,100,List.of(0.0,50.0,100.0),BigDecimal.ONE,BigDecimal.ONE);
        when(source.snapshots()).thenReturn(List.of(new PopulationSource.SnapshotInfo("second-v1","second-score",2,true,true)));
        measurementSettings.save("test","",second);
        when(source.loadMeasurement("second-score")).thenReturn(new PopulationSnapshot("second-score","source:second-v1",
                List.of(new PopulationSnapshot.Measurement("p1",40),new PopulationSnapshot.Measurement("p2",60))));
        return second;
    }
    @Test void combinedReviewChargesOnceAndPublishesBothMeasurements() {
        var second=prepareTwoMeasurements();
        var plan=workflow.review("reviewer",List.of(definition.id(),second.id()));
        assertEquals(4,plan.additionalCost().intValueExact());assertEquals(0,service.status().spent().signum());
        var generated=workflow.generate("reviewer",plan.token());assertEquals(2,generated.releaseIds().size());
        assertEquals(generated.releaseIds(),workflow.generate("reviewer",plan.token()).releaseIds());
        assertEquals(4,service.status().spent().intValueExact());
        assertTrue(releases.findAll().stream().noneMatch(PrivacyRelease::isPublished));
        assertEquals("PUBLISHED",workflow.publish("reviewer",plan.token()).state());
        assertTrue(releases.findAll().stream().allMatch(PrivacyRelease::isPublished));
        assertEquals("PUBLISHED",workflow.publish("reviewer",plan.token()).state());
        var retry=workflow.review("reviewer",List.of(definition.id(),second.id()));
        assertEquals(0,retry.additionalCost().signum());
        assertEquals(generated.releaseIds(),workflow.generate("reviewer",retry.token()).releaseIds());
        var changed=new MeasurementDefinition(second.id(),"New label for future data",second.units(),second.lowerBound(),second.upperBound(),second.binBoundaries(),second.meanEpsilon(),second.histogramEpsilon());
        measurementSettings.save("editor",second.signature(),changed);
        var recovered=workflow.review("reviewer",List.of(second.id()));
        assertEquals(second.label(),recovered.items().get(0).measurement().label());
        assertEquals(0,recovered.additionalCost().signum());
        workflow.generate("reviewer",recovered.token());workflow.publish("reviewer",recovered.token());
        assertFalse(measurementSettings.visible(second.id()));
        measurementSettings.setVisible(second.id(),true,changed.signature());assertTrue(measurementSettings.visible(second.id()));
        assertEquals(4,service.status().spent().intValueExact());
    }
    @Test void failureInSecondMeasurementRollsBackEntireGenerationAndCanRetry() {
        prepareTwoMeasurements();var plan=workflow.review("reviewer",List.of(definition.id(),"second-score"));
        doThrow(new IllegalStateException("simulated second histogram failure")).when(privacy).privateHistogram(eq(List.of(40.0,60.0)),anyList(),anyDouble());
        assertThrows(IllegalStateException.class,()->workflow.generate("reviewer",plan.token()));
        assertEquals(0,releases.count());assertEquals(0,summaries.count());assertEquals(0,histograms.count());assertEquals(0,service.status().spent().signum());
        reset(privacy);
        assertEquals(2,workflow.generate("reviewer",plan.token()).releaseIds().size());
        assertEquals(4,service.status().spent().intValueExact());
    }
    @Test void publicationIsAtomicAndReviewedSourceChangesAreRejected() {
        prepareTwoMeasurements();var plan=workflow.review("reviewer",List.of(definition.id(),"second-score"));
        var altered=new PopulationSnapshot("second-score","source:second-v1",List.of(new PopulationSnapshot.Measurement("p1",99),new PopulationSnapshot.Measurement("p2",60)));
        when(source.loadMeasurement("second-score")).thenReturn(altered);
        assertThrows(IllegalStateException.class,()->workflow.generate("reviewer",plan.token()));
        verifyNoInteractions(privacy);assertEquals(0,service.status().spent().signum());
        when(source.loadMeasurement("second-score")).thenReturn(new PopulationSnapshot("second-score","source:second-v1",List.of(new PopulationSnapshot.Measurement("p1",40),new PopulationSnapshot.Measurement("p2",60))));
        workflow.generate("reviewer",plan.token());
        when(source.loadMeasurement("second-score")).thenReturn(altered);
        assertThrows(ResponseStatusException.class,()->workflow.publish("reviewer",plan.token()));
        assertTrue(releases.findAll().stream().noneMatch(PrivacyRelease::isPublished));
        assertEquals(4,service.status().spent().intValueExact());
    }
    @Test void sourceChangeBetweenPreflightAndSamplingIsRejectedAndRolledBack() {
        prepareTwoMeasurements();var plan=workflow.review("reviewer",List.of(definition.id(),"second-score"));
        var original=new PopulationSnapshot("second-score","source:second-v1",List.of(new PopulationSnapshot.Measurement("p1",40),new PopulationSnapshot.Measurement("p2",60)));
        var changed=new PopulationSnapshot("second-score","source:second-v1",List.of(new PopulationSnapshot.Measurement("p1",41),new PopulationSnapshot.Measurement("p2",60)));
        when(source.loadMeasurement("second-score")).thenReturn(original,changed);
        assertThrows(IllegalStateException.class,()->workflow.generate("reviewer",plan.token()));
        assertEquals(0,releases.count());assertEquals(0,service.status().spent().signum());
    }
    @Test void insufficientCombinedBudgetBlocksReviewWithoutSampling() {
        prepareTwoMeasurements();service.generate("operator");when(source.load()).thenReturn(snapshot("v2"));clearInvocations(privacy);
        assertThrows(IllegalStateException.class,()->workflow.review("reviewer",List.of(definition.id(),"second-score")));
        verifyNoInteractions(privacy);assertEquals(2,service.status().spent().intValueExact());assertEquals(0,reviews.count());
    }
    @Test void reviewsRejectDuplicateMeasurementsWrongOwnerAndExpiredTokens() {
        prepareTwoMeasurements();assertThrows(IllegalArgumentException.class,()->workflow.review("reviewer",List.of(definition.id(),definition.id())));
        var plan=workflow.review("reviewer",List.of(definition.id()));
        assertThrows(ResponseStatusException.class,()->workflow.generate("different-admin",plan.token()));
        var record=reviews.findById(plan.token()).orElseThrow();record.expiresAt=java.time.Instant.now().minusSeconds(1);reviews.saveAndFlush(record);
        assertThrows(IllegalStateException.class,()->workflow.generate("reviewer",plan.token()));
        assertEquals(0,service.status().spent().signum());
    }
    @Test void startupCreatesNoPolicyOrStatisticsAndDraftIsNotReadable() {
        assertEquals(0, summaries.count()); assertEquals(0, budgets.count());
        assertThrows(IllegalStateException.class, () -> service.generate("test"));
        assertEquals(503, assertThrows(ResponseStatusException.class, comparisons::readSummary).getStatusCode().value());
        service.initialisePolicy("test");
        Long id = service.generate("test");
        assertFalse(releases.findById(id).orElseThrow().isPublished());
        assertEquals(503, assertThrows(ResponseStatusException.class, () -> comparisons.readComparison("p1")).getStatusCode().value());
        service.publish(id, "reviewer");
        var result = comparisons.readComparison("p1");
        assertEquals("demo units", result.units());
        assertEquals(List.of(0.0, 20.0, 50.0, 100.0), histograms.findById(id).orElseThrow().histogram().boundaries());
        assertEquals(0, new BigDecimal("2").compareTo(service.status().spent()));
        assertEquals(id, service.generate("retry"));
        service.publish(id, "retry");
        assertEquals(1, releases.count());
        verify(privacy, times(1)).privateMean(anyList(), anyDouble(), anyDouble(), anyDouble());
        verify(privacy, times(1)).privateHistogram(anyList(), anyList(), anyDouble());
    }
    @Test void budgetPersistsAcrossVersionsAndBlocksBeforeSampling() {
        service.initialisePolicy("test");
        service.generate("test");
        when(source.load()).thenReturn(snapshot("v2")); service.generate("test");
        when(source.load()).thenReturn(snapshot("v3"));
        assertThrows(IllegalStateException.class, () -> service.generate("test"));
        assertEquals(2, summaries.count()); assertEquals(2, releases.count());
        assertEquals(0, service.status().remaining().signum());
        verify(privacy, times(2)).privateMean(anyList(), anyDouble(), anyDouble(), anyDouble());
        service.initialisePolicy("retry");
        assertEquals(0, service.status().remaining().signum());
    }
    @Test void failedGenerationRollsBackChargeAndResults() {
        service.initialisePolicy("test");
        doThrow(new IllegalStateException("simulated sampling failure")).when(privacy).privateHistogram(anyList(), anyList(), anyDouble());
        assertThrows(IllegalStateException.class, () -> service.generate("test"));
        assertEquals(0, summaries.count()); assertEquals(0, releases.count()); assertEquals(0, histograms.count());
        assertEquals(0, service.status().spent().signum());
    }
    @Test void legacyAdoptionChargesWithoutResamplingAndNeedsPublication() {
        var snapshot = snapshot("v1");
        var mean = summaries.saveAndFlush(new PopulationSummaryEntity("simulated-score", "v1", 47.5, 0, 100, 1, 2, snapshot.fingerprint()));
        histograms.saveAndFlush(new PopulationHistogramEntity(mean, new ProtectedHistogram(0, 100, List.of(1.0, 1.0)), 1));
        service.initialisePolicy("test");
        assertThrows(IllegalStateException.class, () -> service.generate("test"));
        assertEquals(1, service.status().unaccountedSummaries());
        service.adoptLegacy("reviewer"); service.adoptLegacy("retry");
        assertEquals(0, new BigDecimal("2").compareTo(service.status().spent()));
        assertFalse(releases.findById(mean.getId()).orElseThrow().isPublished());
        service.publish(mean.getId(), "reviewer");
        assertEquals(47.5, comparisons.readComparison("p1").summary().getProtectedMean());
        verifyNoInteractions(privacy);
    }
    @Test void failedAdoptionIsAtomicAndDoesNotEraseHistory() {
        for (int i = 0; i < 3; i++) {
            var mean = summaries.saveAndFlush(new PopulationSummaryEntity("simulated-score", "old" + i, 50, 0, 100, 1, 2, "old"));
            histograms.saveAndFlush(new PopulationHistogramEntity(mean, new ProtectedHistogram(0, 100, List.of(1.0)), 1));
        }
        service.initialisePolicy("test");
        assertThrows(IllegalStateException.class, () -> service.adoptLegacy("test"));
        assertEquals(0, releases.count()); assertEquals(0, service.status().spent().signum());
        assertEquals(3, summaries.count()); verifyNoInteractions(privacy);
    }
    @Test void simultaneousRetriesCreateOneRelease() throws Exception {
        service.initialisePolicy("test");
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Callable<Long> call = () -> { start.await(); return service.generate("concurrent-test"); };
            Future<Long> a = executor.submit(call); Future<Long> b = executor.submit(call); start.countDown();
            assertEquals(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));
            assertEquals(1, releases.count());
            assertEquals(0, new BigDecimal("2").compareTo(service.status().spent()));
        } finally { executor.shutdownNow(); }
    }
    @Test void competingVersionsCannotOverspendRemainingBudget() throws Exception {
        service.initialisePolicy("test"); service.generate("test");
        when(source.load()).thenAnswer(invocation -> snapshot(Thread.currentThread().getName()));
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Callable<Boolean> call = () -> { start.await(); try { service.generate("concurrent-test"); return true; }
                catch (IllegalStateException exhausted) { return false; } };
            Future<Boolean> a = executor.submit(call); Future<Boolean> b = executor.submit(call); start.countDown();
            assertNotEquals(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));
            assertEquals(2, releases.count()); assertEquals(0, service.status().remaining().signum());
        } finally { executor.shutdownNow(); }
    }
    @Test void sourceChangesPreventPublishingAndDoNotRefundDraft() {
        service.initialisePolicy("test"); Long id = service.generate("test");
        when(source.load()).thenReturn(new PopulationSnapshot("simulated-score", "v1", List.of(new PopulationSnapshot.Measurement("p1", 99))));
        assertThrows(ResponseStatusException.class, () -> service.publish(id, "test"));
        assertThrows(ResponseStatusException.class, () -> service.generate("test"));
        assertFalse(releases.findById(id).orElseThrow().isPublished());
        assertEquals(0, new BigDecimal("2").compareTo(service.status().spent()));
    }
    @Test void missingLedgerDoesNotResetBudget() {
        service.initialisePolicy("test"); Long id = service.generate("test");
        releases.deleteById(id);
        assertThrows(IllegalStateException.class, () -> service.generate("test"));
    }
}
