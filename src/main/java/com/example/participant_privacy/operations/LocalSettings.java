package com.example.participant_privacy.operations;

import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.support.ResourcePropertySource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.boot.context.properties.bind.*;
import com.example.participant_privacy.release.MeasurementDefinition;
import com.example.participant_privacy.source.JdbcPopulationSource;

/** Local commands deliberately run without a web server, Hibernate, or startup DDL. */
public final class LocalSettings {
    public final StandardEnvironment environment = new StandardEnvironment();
    public LocalSettings() throws java.io.IOException {
        environment.getPropertySources().addLast(new ResourcePropertySource("classpath:application-source-demo.properties"));
    }
    public DriverManagerDataSource applicationDatabase() {
        return new DriverManagerDataSource(required("spring.datasource.url"), required("spring.datasource.username"), required("spring.datasource.password"));
    }
    public String required(String key) { return environment.getRequiredProperty(key); }
    public MeasurementDefinition definition() {
        return Binder.get(environment).bind("demo.measurement", Bindable.of(MeasurementDefinition.class)).get();
    }
    public JdbcPopulationSource source() {
        return new JdbcPopulationSource(required("source.datasource.url"),required("source.datasource.username"),
                required("source.datasource.password"),required("source.snapshot-id"),definition()) {
            @Override public com.example.participant_privacy.source.PopulationSnapshot load() {
                // Resolve lazily so diagnostics can still report an unavailable application database first.
                String selected=required("source.snapshot-id");
                var jdbc=new org.springframework.jdbc.core.JdbcTemplate(applicationDatabase());
                if(jdbc.queryForObject("SELECT count(*) FROM information_schema.tables WHERE table_schema='public' AND table_name='source_selection'",Integer.class)>0) {
                    var rows=jdbc.queryForList("SELECT snapshot_id FROM source_selection WHERE measurement=?",String.class,definition().id());
                    if(!rows.isEmpty()) selected=rows.get(0);
                }
                return loadVersion("source:"+selected);
            }
        };
    }
}
