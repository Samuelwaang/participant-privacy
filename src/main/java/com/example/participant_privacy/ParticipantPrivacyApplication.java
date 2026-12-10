package com.example.participant_privacy;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class ParticipantPrivacyApplication {

	public static void main(String[] args) {
		var arguments = java.util.Arrays.asList(args);
		if (arguments.contains("--diagnose") || arguments.contains("--migrate-database")) {
			if (arguments.stream().filter(a -> java.util.List.of("--diagnose", "--migrate-database", "--provision-account", "--release-command").contains(a)).count() != 1)
				throw new IllegalArgumentException("Choose one administrator operation.");
			try {
				var settings = new com.example.participant_privacy.operations.LocalSettings();
				if (arguments.contains("--diagnose")) System.out.println(com.example.participant_privacy.operations.ReleaseDiagnostics.inspect(settings.applicationDatabase(), settings.source(), settings.definition()).format());
				else com.example.participant_privacy.operations.DatabaseMigration.run(settings, arguments.contains("--adopt-existing"));
			} catch (Exception ex) { throw new IllegalStateException("Local operation failed. Check configuration, database availability and migration instructions.", ex); }
			return;
		}
		boolean provision = java.util.Arrays.asList(args).contains("--provision-account");
		boolean release = java.util.Arrays.asList(args).contains("--release-command");
		if (provision && release) throw new IllegalArgumentException("Choose only one administrator command.");
		SpringApplication app = new SpringApplication(ParticipantPrivacyApplication.class);
		if (provision || release) {
			app.setWebApplicationType(org.springframework.boot.WebApplicationType.NONE);
			app.setAdditionalProfiles("source-demo", provision ? "provision-account" : "release-command");
		}
		var context = app.run(args);
		if (provision || release) context.close();
	}

}
