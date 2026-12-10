package com.example.participant_privacy.auth;

import com.example.participant_privacy.source.PopulationSource;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Profile("source-demo")
public class AccountService implements UserDetailsService {
    private final UserAccountRepository accounts;
    private final PasswordEncoder passwords;
    private final PopulationSource source;

    public AccountService(UserAccountRepository accounts, PasswordEncoder passwords, PopulationSource source) {
        this.accounts = accounts;
        this.passwords = passwords;
        this.source = source;
    }

    @Override @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String username) {
        return accounts.findByUsername(username).map(AccountPrincipal::new)
                .orElseThrow(() -> new UsernameNotFoundException("Invalid credentials"));
    }

    /** Used by local provisioning and authenticated participant-account administration. */
    @Transactional
    public void createAccount(String username, String participantId, String temporaryPassword) {
        if (username == null || !username.matches("[a-zA-Z0-9._-]{3,64}")) {
            throw new IllegalArgumentException("Username must have 3-64 letters, numbers, dots, underscores or hyphens.");
        }
        validatePassword(temporaryPassword);
        if(!source.participantExists(participantId)) throw new IllegalStateException("Participant ID is missing from the source registry.");
        if (accounts.findByUsername(username).isPresent() || accounts.existsByParticipantId(participantId)) {
            throw new IllegalArgumentException("An account already exists for this username or participant.");
        }
        accounts.save(new UserAccount(username, participantId, passwords.encode(temporaryPassword),
                Instant.now().plus(Duration.ofHours(24))));
    }

    /** Administrator bootstrap is local-only. No HTTP endpoint creates or promotes admins. */
    @Transactional
    public void createAdministrator(String username, String temporaryPassword) {
        if (username == null || !username.matches("[a-zA-Z0-9._-]{3,64}"))
            throw new IllegalArgumentException("Username must have 3-64 letters, numbers, dots, underscores or hyphens.");
        validatePassword(temporaryPassword);
        if (accounts.findByUsername(username).isPresent()) throw new IllegalArgumentException("Username already exists.");
        accounts.save(UserAccount.administrator(username, passwords.encode(temporaryPassword), Instant.now().plus(Duration.ofHours(24))));
    }
    @Transactional(readOnly=true)
    public String administratorName(AccountPrincipal principal) {
        UserAccount account = current(principal);
        if (account.isMustChangePassword() || account.getRole() != UserAccount.Role.ADMIN)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return account.getUsername();
    }

    @Transactional
    public void resetTemporaryPassword(String username, String temporaryPassword) {
        validatePassword(temporaryPassword);
        UserAccount account = accounts.findByUsername(username)
                .orElseThrow(() -> new IllegalArgumentException("Account not found."));
        if (!account.isEnabled()) throw new IllegalArgumentException("Account is disabled.");
        if (passwords.matches(temporaryPassword, account.getPasswordHash())) {
            throw new IllegalArgumentException("Choose a different temporary password.");
        }
        account.resetTemporaryPassword(passwords.encode(temporaryPassword), Instant.now().plus(Duration.ofHours(24)));
    }

    @Transactional(readOnly = true)
    public UserAccount current(AccountPrincipal principal) {
        if (principal == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        UserAccount account = accounts.findById(principal.accountId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        // Check fresh database state so old sessions stop working after a password change or disable.
        if (!account.isEnabled() || account.getCredentialVersion() != principal.credentialVersion()
                || (account.isMustChangePassword() && (account.getTemporaryPasswordExpiresAt() == null
                || !account.getTemporaryPasswordExpiresAt().isAfter(Instant.now())))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return account;
    }

    @Transactional(readOnly = true)
    public String participantId(AccountPrincipal principal) {
        UserAccount account = current(principal);
        if (account.isMustChangePassword() || account.getRole() != UserAccount.Role.PARTICIPANT) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return account.getParticipantId();
    }

    @Transactional
    public void changePassword(AccountPrincipal principal, String currentPassword, String newPassword) {
        UserAccount account = current(principal);
        if (currentPassword == null || currentPassword.getBytes(StandardCharsets.UTF_8).length > 72
                || !passwords.matches(currentPassword, account.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Current password is incorrect.");
        }
        try { validatePassword(newPassword); }
        catch (IllegalArgumentException ex) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage()); }
        if (passwords.matches(newPassword, account.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a different password.");
        }
        account.changePassword(passwords.encode(newPassword));
    }

    private static final java.security.SecureRandom TEMPORARY_PASSWORD_RANDOM = new java.security.SecureRandom();

    @Transactional(readOnly=true)
    public AccountPage listParticipants(AccountPrincipal principal, String search, int page) {
        administratorName(principal);
        if (search == null || search.length()>64 || page<0 || page>100000)
            throw new IllegalArgumentException("Invalid account search or page.");
        var result=accounts.findByRoleAndUsernameContainingIgnoreCase(UserAccount.Role.PARTICIPANT, search.trim(),
                org.springframework.data.domain.PageRequest.of(page,25,org.springframework.data.domain.Sort.by("username")));
        return new AccountPage(result.getContent().stream().map(AccountService::accountView).toList(),page,result.getTotalPages(),result.getTotalElements());
    }

    @Transactional
    public IssuedPassword issueParticipant(AccountPrincipal principal, String username, String participantId) {
        administratorName(principal);
        if(participantId==null || participantId.isBlank() || participantId.length()>64)
            throw new IllegalArgumentException("A valid source participant ID is required.");
        String temporary=generateTemporaryPassword();
        createAccount(username,participantId,temporary);
        accounts.flush();
        return new IssuedPassword(accountView(accounts.findByUsername(username).orElseThrow()),temporary);
    }

    @Transactional
    public IssuedPassword resetParticipant(AccountPrincipal principal, Long id, Long expectedVersion) {
        administratorName(principal);
        UserAccount account=managedParticipant(id,expectedVersion);
        if(!account.isEnabled()) throw new IllegalStateException("Enable this account before resetting its password.");
        String temporary=generateTemporaryPassword();
        account.resetTemporaryPassword(passwords.encode(temporary),Instant.now().plus(Duration.ofHours(24)));
        accounts.flush();
        return new IssuedPassword(accountView(account),temporary);
    }

    @Transactional
    public AccountView updateParticipantAccess(AccountPrincipal principal,Long id,Long expectedVersion,String action) {
        administratorName(principal);
        UserAccount account=managedParticipant(id,expectedVersion);
        switch(action==null ? "" : action) {
            case "disable" -> account.setEnabled(false);
            case "enable" -> account.setEnabled(true);
            case "revoke-sessions" -> account.revokeSessions();
            default -> throw new IllegalArgumentException("Unknown account action.");
        }
        accounts.flush();
        return accountView(account);
    }

    private UserAccount managedParticipant(Long id, Long expectedVersion) {
        UserAccount account=accounts.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Participant account not found."));
        // These endpoints can never alter administrator credentials or roles.
        if(account.getRole()!=UserAccount.Role.PARTICIPANT)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Participant account not found.");
        if(expectedVersion==null || expectedVersion!=account.getRowVersion())
            throw new IllegalStateException("This account changed. Refresh the list before trying again.");
        return account;
    }
    private static String generateTemporaryPassword() {
        byte[] bytes=new byte[24]; TEMPORARY_PASSWORD_RANDOM.nextBytes(bytes);
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
    private static AccountView accountView(UserAccount account) {
        boolean expired=account.isMustChangePassword() && (account.getTemporaryPasswordExpiresAt()==null
                || !account.getTemporaryPasswordExpiresAt().isAfter(Instant.now()));
        String status=!account.isEnabled()?"DISABLED":expired?"TEMPORARY_PASSWORD_EXPIRED":account.isMustChangePassword()?"PASSWORD_CHANGE_REQUIRED":"ACTIVE";
        return new AccountView(account.getId(),account.getUsername(),account.getParticipantId(),account.isEnabled(),status,
                account.getTemporaryPasswordExpiresAt(),account.getRowVersion());
    }
    public record AccountView(Long id,String username,String participantId,boolean enabled,String status,Instant temporaryPasswordExpiresAt,long version) {}
    public record AccountPage(java.util.List<AccountView> accounts,int page,int totalPages,long totalAccounts) {}
    public record IssuedPassword(AccountView account,String temporaryPassword) {}

    private static void validatePassword(String value) {
        if (value == null || value.codePointCount(0, value.length()) < 12
                || value.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("Use at least 12 characters and no more than 72 UTF-8 bytes.");
        }
    }
}
