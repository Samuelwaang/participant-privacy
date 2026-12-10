package com.example.participant_privacy.release;

import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;

public interface PrivacyBudgetRepository extends JpaRepository<PrivacyBudget, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from PrivacyBudget b where b.id = 1")
    Optional<PrivacyBudget> lockBudget();
}
