package com.example.participant_privacy.release;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
@Profile("release-command")
public class ReleaseCommandRunner implements ApplicationRunner {
    private final ReleaseService releases;
    private final Environment env;
    public ReleaseCommandRunner(ReleaseService releases, Environment env) { this.releases = releases; this.env = env; }
    @Override public void run(ApplicationArguments args) {
        String action = env.getRequiredProperty("RELEASE_ACTION");
        String actor = env.getProperty("RELEASE_ACTOR");
        switch (action) {
            case "initialise-policy" -> System.out.println(releases.initialisePolicy(actor));
            case "adopt-legacy" -> System.out.println(releases.adoptLegacy(actor));
            case "generate" -> System.out.println("Draft saved/reused. Release ID: " + releases.generate(actor));
            case "publish" -> {
                releases.publish(env.getRequiredProperty("RELEASE_ID", Long.class), actor);
                System.out.println("Release published/reused. No additional noise or charge.");
            }
            case "status" -> System.out.println(releases.status());
            default -> throw new IllegalArgumentException("Unknown release action.");
        }
    }
}
