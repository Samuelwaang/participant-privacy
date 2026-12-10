package com.example.participant_privacy.admin;

import com.example.participant_privacy.auth.*;
import com.example.participant_privacy.release.*;
import com.example.participant_privacy.source.*;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController @Profile("source-demo") @RequestMapping("/api/admin")
public class MeasurementWorkflowController {
    private final AccountService accounts;
    private final MeasurementSettings settings;
    private final SnapshotSelectionService selection;
    private final PopulationSource source;
    private final PrivacyReleaseRepository releases;
    private final ReleaseWorkflowService workflow;
    public MeasurementWorkflowController(AccountService accounts,MeasurementSettings settings,SnapshotSelectionService selection,
            PopulationSource source,PrivacyReleaseRepository releases,ReleaseWorkflowService workflow) {
        this.accounts=accounts;this.settings=settings;this.selection=selection;this.source=source;this.releases=releases;this.workflow=workflow;
    }
    @GetMapping("/measurements")
    public Catalog catalog(@AuthenticationPrincipal AccountPrincipal principal) {
        accounts.administratorName(principal);
        var rows=settings.all().stream().map(d->new Configured(d,d.signature(),settings.visible(d.id()),selection.selectedVersion(d.id()),
                releases.findFirstBySummaryMeasurementAndPublishedAtIsNotNullOrderByPublishedAtDescSummaryIdDesc(d.id())
                        .map(r->new Published(r.getSummaryId(),r.getDatasetVersion())).orElse(null))).toList();
        return new Catalog(rows,source.snapshots());
    }
    @PostMapping("/measurements/visibility")
    public void visibility(@AuthenticationPrincipal AccountPrincipal principal,@RequestBody Visibility body) {
        accounts.administratorName(principal);settings.setVisible(body.measurement(),body.visible(),body.expectedSignature());
    }
    @PostMapping("/workflow/review")
    public ReleaseWorkflowService.Plan review(@AuthenticationPrincipal AccountPrincipal principal,@RequestBody Review body) {
        return workflow.review(accounts.administratorName(principal),body.measurements());
    }
    @PostMapping("/workflow/generate")
    public ReleaseWorkflowService.Result generate(@AuthenticationPrincipal AccountPrincipal principal,@RequestBody Token body) {
        return workflow.generate(accounts.administratorName(principal),body.token());
    }
    @PostMapping("/workflow/publish")
    public ReleaseWorkflowService.Result publish(@AuthenticationPrincipal AccountPrincipal principal,@RequestBody Token body) {
        return workflow.publish(accounts.administratorName(principal),body.token());
    }
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String,String>> invalid(IllegalArgumentException ex) { return ResponseEntity.badRequest().body(Map.of("message",ex.getMessage())); }
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String,String>> conflict(IllegalStateException ex) { return ResponseEntity.status(409).body(Map.of("message",ex.getMessage())); }
    @ExceptionHandler({org.springframework.dao.DataIntegrityViolationException.class,org.springframework.dao.OptimisticLockingFailureException.class})
    public ResponseEntity<Map<String,String>> stale() { return ResponseEntity.status(409).body(Map.of("message","An overlapping change occurred. Refresh and review again.")); }
    public record Published(Long releaseId,String datasetVersion) {}
    public record Configured(MeasurementDefinition measurement,String signature,boolean visible,String selectedVersion,Published published) {}
    public record Catalog(List<Configured> configured,List<PopulationSource.SnapshotInfo> snapshots) {}
    public record Visibility(String measurement,boolean visible,String expectedSignature) {}
    public record Review(List<String> measurements) {}
    public record Token(String token) {}
}
