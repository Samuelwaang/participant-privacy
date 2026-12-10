package com.example.participant_privacy.operations;

import java.util.*;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.JdbcTemplate;

public final class DatabaseMigration {
    // Exact known legacy tables; unknown/partial schemas require manual review, never automatic baselining.
    private static final Map<String, String> COLUMNS = Map.of(
        "app_user", "id,username,participant_id,password_hash,must_change_password,enabled,temporary_password_expires_at,credential_version,row_version",
        "demo_population_summary", "id,measurement,dataset_version,protected_mean,lower_bound,upper_bound,epsilon,population_size,created_at,source_fingerprint",
        "population_histogram", "summary_id,epsilon,lower_bound,upper_bound,created_at,protected_counts",
        "privacy_budget", "id,total_epsilon,spent_epsilon,historical_epsilon,created_at,created_by",
        "privacy_release", "summary_id,cost,definition,label,units,generated_by,generated_at,legacy,published_at,published_by");

    public static Flyway flyway(DataSource database) {
        return Flyway.configure().dataSource(database).schemas("public").defaultSchema("public")
                .locations("classpath:db/migration").cleanDisabled(true).baselineOnMigrate(false).baselineVersion("0").load();
    }
    public static void migrate(DataSource database, boolean adoptExisting) {
        var jdbc = new JdbcTemplate(database);
        Set<String> tables = new HashSet<>(jdbc.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema='public' AND table_type='BASE TABLE'", String.class));
        if (!tables.contains("flyway_schema_history") && !tables.isEmpty()) {
            if (!adoptExisting) throw new IllegalStateException("Existing schema: back up and review it, then use migrate.ps1 -AdoptExisting. Nothing was changed.");
            if (!tables.equals(COLUMNS.keySet())) throw new IllegalStateException("Unknown or partial legacy schema; adoption refused. Nothing was changed.");
            for (var entry : COLUMNS.entrySet()) {
                Set<String> columns = new HashSet<>(jdbc.queryForList(
                        "SELECT column_name FROM information_schema.columns WHERE table_schema='public' AND table_name=?", String.class, entry.getKey()));
                Set<String> expected = new HashSet<>(Arrays.asList(entry.getValue().split(",")));
                if (entry.getKey().equals("population_histogram")) columns.remove("bin_boundaries");
                if (!columns.equals(expected)) throw new IllegalStateException("Unexpected columns in " + entry.getKey() + "; adoption refused.");
            }
            verifyLegacyTypes(jdbc);
            flyway(database).baseline(); // Explicit baseline at ZERO: all versioned migrations still run.
        }
        flyway(database).migrate();
        flyway(database).validate();
    }
    private static void verifyLegacyTypes(JdbcTemplate jdbc) {
        var integers=Set.of("population_size");
        var longs=Set.of("id","summary_id","credential_version","row_version");
        var bools=Set.of("must_change_password","enabled","legacy");
        var decimals=Set.of("total_epsilon","spent_epsilon","historical_epsilon","cost");
        var doubles=Set.of("protected_mean","lower_bound","upper_bound","epsilon");
        for(String table:COLUMNS.keySet()) for(var column:jdbc.queryForList(
                "SELECT column_name,data_type,character_maximum_length,numeric_precision,numeric_scale FROM information_schema.columns WHERE table_schema='public' AND table_name=?",table)) {
            String name=(String)column.get("column_name");
            String expected=longs.contains(name)?"bigint":integers.contains(name)?"integer":bools.contains(name)?"boolean":
                    decimals.contains(name)?"numeric":doubles.contains(name)?"double precision":name.endsWith("_at")?"timestamp with time zone":"character varying";
            if(!expected.equals(column.get("data_type"))) throw new IllegalStateException("Unexpected column type in "+table+"."+name+"; adoption refused.");
            if(decimals.contains(name) && (((Number)column.get("numeric_precision")).intValue()!=19 || ((Number)column.get("numeric_scale")).intValue()!=6))
                throw new IllegalStateException("Unexpected budget precision; adoption refused.");
            if(expected.equals("character varying")) {
                int minimum=Set.of("definition","protected_counts","bin_boundaries").contains(name)?4000:
                        Set.of("username","participant_id","source_fingerprint").contains(name)?64:255;
                if(column.get("character_maximum_length")==null || ((Number)column.get("character_maximum_length")).intValue()<minimum)
                    throw new IllegalStateException("Unexpected text capacity in "+table+"."+name+"; adoption refused.");
            }
        }
    }
    public static void run(LocalSettings settings, boolean adoptExisting) {
        var database = settings.applicationDatabase();
        String expected = settings.environment.getProperty("MIGRATION_DATABASE", "participant_privacy");
        String actual = new JdbcTemplate(database).queryForObject("SELECT current_database()", String.class);
        if (!expected.equals(actual) || "participant_source_demo".equals(actual) || "postgres".equals(actual))
            throw new IllegalStateException("Unexpected target database; migration refused.");
        migrate(database, adoptExisting);
        System.out.println("Application migrations complete. No releases, scores, or budget amounts were changed.");
    }
}
