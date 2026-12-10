package com.example.participant_privacy.auth;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserAccountRepository extends JpaRepository<UserAccount, Long> {
    Optional<UserAccount> findByUsername(String username);
    org.springframework.data.domain.Page<UserAccount> findByRoleAndUsernameContainingIgnoreCase(
            UserAccount.Role role, String username, org.springframework.data.domain.Pageable pageable);
    boolean existsByParticipantId(String participantId);
}
