package com.example.participant_privacy.auth;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
@Profile("provision-account")
public class ProvisionAccountRunner implements ApplicationRunner {
    private final AccountService accounts;
    private final Environment environment;
    public ProvisionAccountRunner(AccountService accounts, Environment environment) {
        this.accounts = accounts;
        this.environment = environment;
    }
    @Override public void run(ApplicationArguments args) {
        String username = environment.getRequiredProperty("PROVISION_USERNAME");
        String password = environment.getRequiredProperty("PROVISION_TEMP_PASSWORD");
        if (environment.getProperty("PROVISION_RESET", Boolean.class, false)) {
            accounts.resetTemporaryPassword(username, password);
        } else if (environment.getProperty("PROVISION_ADMIN", Boolean.class, false)) {
            accounts.createAdministrator(username,password);
        } else {
            accounts.createAccount(username, environment.getRequiredProperty("PROVISION_PARTICIPANT_ID"), password);
        }
        System.out.println("Account saved. The temporary password expires in 24 hours and must be changed before viewing data.");
    }
}
