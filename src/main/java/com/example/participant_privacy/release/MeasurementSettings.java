package com.example.participant_privacy.release;

import com.example.participant_privacy.source.PopulationSource;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.context.annotation.Profile;
import org.springframework.transaction.annotation.Transactional;

@Service @Profile("source-demo")
public class MeasurementSettings {
    private final MeasurementDefinition defaults;
    private final MeasurementRevisionRepository revisions;
    private final PrivacyBudgetRepository budgets;
    private final MeasurementVisibilityRepository visibility;
    private final PopulationSource source;
    public MeasurementSettings(MeasurementDefinition defaults,MeasurementRevisionRepository revisions,PrivacyBudgetRepository budgets,
            MeasurementVisibilityRepository visibility,PopulationSource source) {
        this.defaults=defaults;this.revisions=revisions;this.budgets=budgets;this.visibility=visibility;this.source=source;
    }
    public String defaultId() { return defaults.id(); }
    @Transactional(readOnly=true) public MeasurementDefinition current() { return current(defaults.id()); }
    @Transactional(readOnly=true) public MeasurementDefinition current(String id) {
        return revisions.findFirstByMeasurementOrderByIdDesc(id).map(MeasurementRevision::definition)
                .orElseGet(()-> { if(defaults.id().equals(id)) return defaults;
                    throw new IllegalArgumentException("Configure this measurement before using it."); });
    }
    @Transactional(readOnly=true) public List<MeasurementDefinition> all() {
        var ids=new TreeSet<>(revisions.measurementIds());ids.add(defaults.id());
        return ids.stream().map(this::current).toList();
    }
    @Transactional(readOnly=true) public boolean visible(String id) {
        current(id);
        return visibility.findById(id).map(MeasurementVisibility::isVisible).orElse(defaults.id().equals(id));
    }
    @Transactional public void setVisible(String id,boolean value,String expectedSignature) {
        lock();
        if(!current(id).signature().equals(expectedSignature)) throw new IllegalStateException("Settings changed. Refresh before changing visibility.");
        var row=visibility.findById(id).orElseGet(()->new MeasurementVisibility(id,value));row.setVisible(value);visibility.save(row);
    }
    @Transactional public MeasurementDefinition save(String actor,String expectedSignature,MeasurementDefinition next) {
        lock();
        if(next==null) throw new IllegalArgumentException("A measurement definition is required.");
        var existing=revisions.findFirstByMeasurementOrderByIdDesc(next.id());
        boolean configured=existing.isPresent() || defaults.id().equals(next.id());
        if(!configured && source.snapshots().stream().noneMatch(s -> s.synthetic() && s.measurement().equals(next.id())))
            throw new IllegalArgumentException("Choose an available synthetic source measurement.");
        String prior=configured?current(next.id()).signature():"";
        if(expectedSignature==null || !prior.equals(expectedSignature)) throw new IllegalStateException("Settings changed. Refresh before saving your edits.");
        if(!prior.equals(next.signature())) revisions.saveAndFlush(new MeasurementRevision(next,actor));
        return next;
    }
    private void lock() { budgets.lockBudget().orElseThrow(()->new IllegalStateException("Initialize the policy before editing settings.")); }
}
