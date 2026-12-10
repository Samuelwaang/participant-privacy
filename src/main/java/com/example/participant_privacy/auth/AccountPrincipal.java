package com.example.participant_privacy.auth;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.CredentialsContainer;

/** Session identity contains no participant measurement. The password hash is erased after login. */
public class AccountPrincipal implements UserDetails, CredentialsContainer {
    private final UserAccount.Role role;
    private final Long accountId;
    private final String username;
    private String passwordHash;
    private final long credentialVersion;
    private final boolean enabled;
    private final boolean mustChangePassword;
    private final Instant expiresAt;

    public AccountPrincipal(UserAccount account) {
        role = account.getRole();
        accountId = account.getId();
        username = account.getUsername();
        passwordHash = account.getPasswordHash();
        credentialVersion = account.getCredentialVersion();
        enabled = account.isEnabled();
        mustChangePassword = account.isMustChangePassword();
        expiresAt = account.getTemporaryPasswordExpiresAt();
    }
    public Long accountId() { return accountId; }
    public long credentialVersion() { return credentialVersion; }
    @Override public String getUsername() { return username; }
    @Override public String getPassword() { return passwordHash; }
    @Override public void eraseCredentials() { passwordHash = null; }
    @Override public boolean isEnabled() { return enabled; }
    @Override public boolean isCredentialsNonExpired() {
        return !mustChangePassword || (expiresAt != null && expiresAt.isAfter(Instant.now()));
    }
    @Override public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority(mustChangePassword ? "CHANGE_PASSWORD" : role.name()));
    }
}
