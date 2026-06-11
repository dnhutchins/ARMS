package edu.virginia.arms.repository;

import edu.virginia.arms.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserRepository extends JpaRepository<User, UUID> {

    /**
     * Find an active (non-deleted) user by username.
     */
    Optional<User> findByUsernameAndDeletedAtIsNull(String username);

    /**
     * Find an enabled, active user by username — the primary lookup for authentication.
     */
    Optional<User> findByUsernameAndEnabledTrueAndDeletedAtIsNull(String username);

    /**
     * Count active (non-deleted) users — used by admin seed logic.
     */
    long countByDeletedAtIsNull();
}
