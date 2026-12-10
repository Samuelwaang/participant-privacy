package com.example.participant_privacy.release;

import com.example.participant_privacy.privacy.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service @Profile("source-demo")
public class ReleaseWorkflowService {
    private final ReleaseService releases;
    private final MeasurementSettings settings;
    private final ReleaseReviewRepository reviews;
    private final PopulationSummaryRepository summaries;
    private final PrivacyReleaseRepository ledger;
    private final PopulationHistogramRepository histograms;
    public ReleaseWorkflowService(ReleaseService releases,MeasurementSettings settings,ReleaseReviewRepository reviews,
            PopulationSummaryRepository summaries,PrivacyReleaseRepository ledger,PopulationHistogramRepository histograms) {
        this.releases=releases;this.settings=settings;this.reviews=reviews;this.summaries=summaries;this.ledger=ledger;this.histograms=histograms;
    }
    @Transactional
    public Plan review(String actor,List<String> measurements) {
        if(measurements==null || measurements.isEmpty() || measurements.size()>20 || new HashSet<>(measurements).size()!=measurements.size()
                || measurements.stream().anyMatch(id->id==null || id.isBlank()))
            throw new IllegalArgumentException("Choose between 1 and 20 distinct configured measurements.");
        var budget=releases.lockForWorkflow();
        var review=new ReleaseReview(actor);
        var rows=new ArrayList<PlanItem>();
        BigDecimal total=BigDecimal.ZERO;
        for(String id:measurements) {
            var definition=settings.current(id);
            var snapshot=releases.loadMeasurement(id);
            if(!id.equals(snapshot.measurement())) throw new IllegalStateException("Source measurement mismatch. Select the correct snapshot.");
            var existing=summaries.findByMeasurementAndDatasetVersion(id,snapshot.version());
            BigDecimal cost=definition.cost();String state="NEW"; Long existingId=null; String frozenDefinition=definition.signature();
            if(existing.isPresent()) {
                ReleaseService.verifySnapshot(existing.get(),snapshot);
                var saved=ledger.findById(existing.get().getId()).orElseThrow(()->new IllegalStateException("Record legacy releases before reviewing."));
                var summary=existing.get();
                var histogram=histograms.findById(summary.getId()).orElse(null);
                if(summary.includesPercentile() && histogram==null) throw new IllegalStateException("A saved histogram is missing. Restore the release before continuing.");
                definition=new MeasurementDefinition(id,saved.getLabel(),saved.getUnits(),summary.getLowerBound(),summary.getUpperBound(),
                        summary.getConfiguredBoundaries()!=null?summary.getConfiguredBoundaries():histogram.histogram().boundaries(),
                        BigDecimal.valueOf(summary.getEpsilon()),BigDecimal.valueOf(summary.getConfiguredHistogramEpsilon()!=null?summary.getConfiguredHistogramEpsilon():histogram.getEpsilon()),summary.getStatistics());
                existingId=existing.get().getId();frozenDefinition=saved.getDefinition();
                cost=BigDecimal.ZERO;state=saved.isPublished()?"PUBLISHED":"DRAFT";
            }
            var item=new ReleaseReview.Item(id,snapshot.version(),frozenDefinition,snapshot.fingerprint());item.releaseId=existingId;
            review.items.add(item);
            rows.add(new PlanItem(definition,snapshot.version(),snapshot.values().size(),cost,state));total=total.add(cost);
        }
        BigDecimal remaining=budget.getTotalEpsilon().subtract(budget.getSpentEpsilon());
        if(total.compareTo(remaining)>0) throw new IllegalStateException("Insufficient budget: this review needs "+total+" epsilon; "+remaining+" remains. Choose fewer measurements or review future-release settings. Do not reset spending.");
        reviews.save(review);
        return new Plan(review.id,review.expiresAt,List.copyOf(rows),total,remaining,remaining.subtract(total));
    }
    @Transactional
    public Result generate(String actor,String token) {
        var budget=releases.lockForWorkflow();
        var review=owned(actor,token);
        if(review.generated) return result(review);
        if(!review.expiresAt.isAfter(Instant.now())) throw new IllegalStateException("This review expired. Validate and review again.");
        // Validate every item before any sampling. Outer transaction makes all writes/charges atomic.
        for(var item:review.items) {
            var snapshot=releases.loadMeasurement(item.measurement);
            if(!item.datasetVersion.equals(snapshot.version()) || !item.fingerprint.equals(snapshot.fingerprint())
                    || (item.releaseId==null && !item.definition.equals(settings.current(item.measurement).signature())))
                throw new IllegalStateException("Source data or settings changed. Return to validation and review again.");
            if(item.releaseId!=null) {
                var saved=ledger.findById(item.releaseId).orElseThrow(()->new IllegalStateException("A reviewed release is missing. Restore it before continuing."));
                if(!saved.getDefinition().equals(item.definition) || (summaries.findById(item.releaseId).orElseThrow().includesPercentile() && !histograms.existsById(item.releaseId)))
                    throw new IllegalStateException("A reviewed release changed. Restore it before continuing.");
            }
        }
        BigDecimal additional=review.items.stream().filter(i->summaries.findByMeasurementAndDatasetVersion(i.measurement,i.datasetVersion).isEmpty())
                .map(i->settings.current(i.measurement).cost()).reduce(BigDecimal.ZERO,BigDecimal::add);
        if(additional.compareTo(budget.getTotalEpsilon().subtract(budget.getSpentEpsilon()))>0)
            throw new IllegalStateException("Budget availability changed. Return to validation and review again.");
        for(var item:review.items) if(item.releaseId==null) item.releaseId=releases.generateFor(item.measurement,actor,item.datasetVersion,item.definition,item.fingerprint);
        review.generated=true;
        return result(review);
    }
    @Transactional
    public Result publish(String actor,String token) {
        releases.lockForWorkflow();
        var review=owned(actor,token);
        if(!review.generated) throw new IllegalStateException("Generate this reviewed draft before publishing.");
        if(review.published) return result(review);
        for(var item:review.items) releases.publish(item.releaseId,actor);
        review.published=true;
        return result(review);
    }
    private ReleaseReview owned(String actor,String token) {
        if(token==null) throw new IllegalArgumentException("A review token is required.");
        var review=reviews.findById(token).orElseThrow(()->new IllegalStateException("Review not found. Validate and review again."));
        if(!review.actor.equals(actor)) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN);
        return review;
    }
    private Result result(ReleaseReview review) { return new Result(review.id,review.published?"PUBLISHED":"DRAFT",review.items.stream().map(i->i.releaseId).toList()); }
    public record PlanItem(MeasurementDefinition measurement,String datasetVersion,int participants,BigDecimal additionalCost,String existingState) {}
    public record Plan(String token,Instant expiresAt,List<PlanItem> items,BigDecimal additionalCost,BigDecimal remainingBefore,BigDecimal remainingAfter) {}
    public record Result(String token,String state,List<Long> releaseIds) {}
}
