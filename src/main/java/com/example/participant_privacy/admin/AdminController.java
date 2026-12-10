package com.example.participant_privacy.admin;

import com.example.participant_privacy.auth.*;
import com.example.participant_privacy.release.*;
import com.example.participant_privacy.source.PopulationSource;
import com.example.participant_privacy.operations.ReleaseDiagnostics;
import javax.sql.DataSource;
import java.math.BigDecimal;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** Each operation also checks fresh account state, including revocation of an existing session. */
@RestController
@Profile("source-demo")
@RequestMapping("/api/admin")
public class AdminController {
    private final AccountService accounts;
    private final ReleaseService releases;
    private final PrivacyBudgetRepository budgets;
    private final MeasurementSettings measurementSettings;
    private final DemoBudgetSettings defaults;
    private final DataSource database;
    private final PopulationSource source;
    private final com.example.participant_privacy.source.SnapshotSelectionService selection;
    private final PrivacyReleaseRepository releaseRepository;

    public AdminController(AccountService accounts, ReleaseService releases, PrivacyBudgetRepository budgets,
            MeasurementSettings measurementSettings, DemoBudgetSettings defaults, DataSource database,
            PopulationSource source, com.example.participant_privacy.source.SnapshotSelectionService selection, PrivacyReleaseRepository releaseRepository) {
        this.accounts=accounts; this.releases=releases; this.budgets=budgets; this.measurementSettings=measurementSettings;
        this.defaults=defaults; this.database=database; this.source=source; this.selection=selection; this.releaseRepository=releaseRepository;
    }
    @GetMapping("/overview")
    public Overview overview(@AuthenticationPrincipal AccountPrincipal principal) {
        String operator=accounts.administratorName(principal);
        MeasurementDefinition definition=measurementSettings.current();
        return new Overview(operator,definition,definition.signature(),selection.selectedVersion(),definition.cost(),defaults,
                budgets.existsById(1L) ? releases.status() : null,
                releaseRepository.findFirstBySummaryMeasurementAndPublishedAtIsNotNullOrderByPublishedAtDescSummaryIdDesc(definition.id()).map(r -> new Published(r.getSummaryId(),r.getDatasetVersion(),r.getPublishedAt())).orElse(null));
    }
    @GetMapping("/snapshots")
    public java.util.List<PopulationSource.SnapshotInfo> snapshots(@AuthenticationPrincipal AccountPrincipal principal) {
        accounts.administratorName(principal); return source.snapshots();
    }
    @PostMapping("/snapshots/validate")
    public com.example.participant_privacy.source.SnapshotSelectionService.Validation validateSnapshot(@AuthenticationPrincipal AccountPrincipal principal,@RequestBody SnapshotRequest body) {
        accounts.administratorName(principal); return selection.validate(body.id(),body.measurement()==null?measurementSettings.defaultId():body.measurement());
    }
    @PostMapping("/snapshots/select")
    public com.example.participant_privacy.source.SnapshotSelectionService.Validation selectSnapshot(@AuthenticationPrincipal AccountPrincipal principal,@RequestBody SnapshotRequest body) {
        String actor=accounts.administratorName(principal);
        String measurement=body.measurement()==null?measurementSettings.defaultId():body.measurement();
        measurementSettings.current(measurement);
        return selection.select(body.id(),body.expectedVersion(),actor,measurement);
    }
    public record SnapshotRequest(String id,String expectedVersion,String measurement) {}
    public record Published(Long releaseId,String datasetVersion,java.time.Instant publishedAt) {}
    @GetMapping("/diagnostics")
    public ReleaseDiagnostics.Report diagnostics(@AuthenticationPrincipal AccountPrincipal principal) {
        accounts.administratorName(principal);
        return ReleaseDiagnostics.inspect(database,source,measurementSettings.current());
    }
    @PostMapping("/measurement")
    public MeasurementDefinition saveMeasurement(@AuthenticationPrincipal AccountPrincipal principal,@RequestBody MeasurementRequest body) {
        return measurementSettings.save(accounts.administratorName(principal),body.expectedSignature(),body.measurement());
    }
    public record MeasurementRequest(String expectedSignature,MeasurementDefinition measurement) {}
    @PostMapping("/policy")
    public ReleaseService.BudgetStatus policy(@AuthenticationPrincipal AccountPrincipal principal, @RequestBody PolicyRequest body) {
        return releases.initialisePolicy(accounts.administratorName(principal),new DemoBudgetSettings(body.totalEpsilon(),body.historicalEpsilon()));
    }
    @PostMapping("/releases/generate")
    public Map<String,Long> generate(@AuthenticationPrincipal AccountPrincipal principal,@RequestBody GenerateRequest body) {
        String actor=accounts.administratorName(principal);
        if(body.datasetVersion()==null || body.datasetVersion().isBlank() || body.definitionSignature()==null || body.definitionSignature().isBlank())
            throw new IllegalArgumentException("Review the selected snapshot and settings before generating.");
        return Map.of("releaseId",releases.generate(actor,body.datasetVersion(),body.definitionSignature()));
    }
    @PostMapping("/releases/{id}/publish")
    public void publish(@AuthenticationPrincipal AccountPrincipal principal,@PathVariable Long id) {
        releases.publish(id,accounts.administratorName(principal));
    }
    @GetMapping("/releases/{id}/saved")
    public ResponseEntity<ReleaseService.SavedDraft> saved(@AuthenticationPrincipal AccountPrincipal principal,@PathVariable Long id) {
        accounts.administratorName(principal);
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore()).body(releases.inspectSaved(id));
    }
    @PostMapping("/releases/{id}/saved/publish")
    public void publishSaved(@AuthenticationPrincipal AccountPrincipal principal,@PathVariable Long id) {
        releases.publishSaved(id,accounts.administratorName(principal));
    }
    @PostMapping("/releases/adopt-legacy")
    public ReleaseService.BudgetStatus adopt(@AuthenticationPrincipal AccountPrincipal principal) {
        return releases.adoptLegacy(accounts.administratorName(principal));
    }
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String,String>> invalid(IllegalArgumentException ex) {
        return ResponseEntity.badRequest().body(Map.of("message",ex.getMessage()));
    }
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String,String>> conflict(IllegalStateException ex) {
        return ResponseEntity.status(409).body(Map.of("message",ex.getMessage()));
    }
    @ExceptionHandler(org.springframework.dao.DataIntegrityViolationException.class)
    public ResponseEntity<Map<String,String>> concurrentChange() {
        return ResponseEntity.status(409).body(Map.of("message","A conflicting change occurred. Refresh before retrying."));
    }
    public record PolicyRequest(BigDecimal totalEpsilon,BigDecimal historicalEpsilon) {}
    public record GenerateRequest(String datasetVersion,String definitionSignature) {}
    public record Overview(String operator,MeasurementDefinition measurement,String definitionSignature,String datasetVersion,
            BigDecimal releaseCost,DemoBudgetSettings defaults,ReleaseService.BudgetStatus budget,Published publishedComparison) {}
}
