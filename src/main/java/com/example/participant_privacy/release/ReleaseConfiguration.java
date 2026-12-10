package com.example.participant_privacy.release;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@Configuration
@Profile("source-demo")
@EnableConfigurationProperties({MeasurementDefinition.class, DemoBudgetSettings.class})
public class ReleaseConfiguration {}
