package com.example.participant_privacy.auth;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "app_user")
public class UserAccount {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, unique = true, length = 64)
    private String username;
    @Column(unique = true, length = 64)
    private String participantId;
    public enum Role { PARTICIPANT, ADMIN }
    @Enumerated(EnumType.STRING)
    @Column(name="account_role", nullable=false, length=16)
    private Role role = Role.PARTICIPANT;
    @Column(nullable = false)
    private String passwordHash;
    private boolean mustChangePassword = true;
    private boolean enabled = true;
    private Instant temporaryPasswordExpiresAt;
    private long credentialVersion;
    @Version private long rowVersion;

    protected UserAccount() {}
    public UserAccount(String username, String participantId, String passwordHash, Instant expiresAt) {
        this.username = username;
        this.participantId = participantId;
        this.passwordHash = passwordHash;
        this.temporaryPasswordExpiresAt = expiresAt;
    }
    public static UserAccount administrator(String username, String passwordHash, Instant expiresAt) {
        UserAccount account = new UserAccount(username, null, passwordHash, expiresAt);
        account.role = Role.ADMIN;
        return account;
    }
    public Role getRole() { return role; }
    public Long getId() { return id; }
    public String getUsername() { return username; }
    public String getParticipantId() { return participantId; }
    public String getPasswordHash() { return passwordHash; }
    public boolean isMustChangePassword() { return mustChangePassword; }
    public boolean isEnabled() { return enabled; }
    public Instant getTemporaryPasswordExpiresAt() { return temporaryPasswordExpiresAt; }
    public long getRowVersion() { return rowVersion; }
    public void revokeSessions() { credentialVersion++; }
    public void setEnabled(boolean value) {
        if (enabled != value) { enabled = value; credentialVersion++; }
    }
    public long getCredentialVersion() { return credentialVersion; }
    public void changePassword(String hash) {
        passwordHash = hash;
        mustChangePassword = false;
        temporaryPasswordExpiresAt = null;
        credentialVersion++;
    }
    public void resetTemporaryPassword(String hash, Instant expiresAt) {
        passwordHash = hash;
        mustChangePassword = true;
        temporaryPasswordExpiresAt = expiresAt;
        credentialVersion++;
    }
}
