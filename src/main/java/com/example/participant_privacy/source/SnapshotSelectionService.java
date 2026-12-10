package com.example.participant_privacy.source;

import com.example.participant_privacy.release.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.context.annotation.Profile;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("source-demo")
public class SnapshotSelectionService {
    private final SourceSelectionRepository selections;
    private final PrivacyBudgetRepository budgets;
    private final PopulationSource source;
    private final MeasurementDefinition definition;
    private final String defaultSnapshot;
    public SnapshotSelectionService(SourceSelectionRepository selections,PrivacyBudgetRepository budgets,PopulationSource source,
            MeasurementDefinition definition,@Value("${source.snapshot-id}") String defaultSnapshot) {
        this.selections=selections;this.budgets=budgets;this.source=source;this.definition=definition;this.defaultSnapshot=defaultSnapshot;
    }
    @Transactional(readOnly=true)
    public String selectedVersion() { return selectedVersion(definition.id()); }
    @Transactional(readOnly=true) public String selectedVersion(String measurement) {
        String id=selections.findById(measurement).map(SourceSelection::getSnapshotId).orElse(definition.id().equals(measurement)?defaultSnapshot:null);
        return id==null?null:"source:"+id;
    }
    public Validation validate(String id) { return validate(id,definition.id()); }
    public Validation validate(String id,String measurement) {
        if(id==null || id.isBlank() || id.length()>64) throw new IllegalArgumentException("Choose a source snapshot.");
        var snapshot=source.loadVersion("source:"+id);
        if(!measurement.equals(snapshot.measurement())) throw new IllegalStateException("Snapshot measurement does not match the configured measurement.");
        return new Validation(id,snapshot.version(),snapshot.measurement(),snapshot.values().size(),"Valid synthetic snapshot: participant IDs, scores and declared count checked.");
    }
    @Transactional
    public Validation select(String id,String expectedVersion,String actor) { return select(id,expectedVersion,actor,definition.id()); }
    @Transactional public Validation select(String id,String expectedVersion,String actor,String measurement) {
        budgets.lockBudget().orElseThrow(()->new IllegalStateException("Initialize the policy before selecting a snapshot."));
        if(!java.util.Objects.equals(selectedVersion(measurement),expectedVersion)) throw new IllegalStateException("The selected snapshot changed. Refresh before selecting again.");
        var validated=validate(id,measurement); // Revalidate on selection, not just on the optional check button.
        var existing=selections.findById(measurement);
        if(existing.isEmpty()) selections.save(new SourceSelection(measurement,id,actor));
        else if(!existing.get().getSnapshotId().equals(id)) existing.get().select(id,actor);
        return validated;
    }
    public record Validation(String id,String datasetVersion,String measurement,int participants,String message) {}
}
