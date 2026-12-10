package com.example.participant_privacy.release;
import jakarta.persistence.*;
@Entity @Table(name="measurement_visibility")
public class MeasurementVisibility {
    @Id @Column(length=64) private String measurement;
    @Column(nullable=false) private boolean visible;
    @Version private long version;
    protected MeasurementVisibility() {}
    public MeasurementVisibility(String measurement,boolean visible) { this.measurement=measurement;this.visible=visible; }
    public boolean isVisible() { return visible; }
    public void setVisible(boolean visible) { this.visible=visible; }
}
