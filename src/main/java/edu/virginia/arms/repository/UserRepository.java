package edu.virginia.arms.repository;

import edu.virginia.arms.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserRepository extends JpaRepository<User, UUID> {

    /**
     * Find an active (non-deleted) user by username.
     */
    Optional<User> findByUsernameAndDeletedAtIsNull(String username);

    /** Whether the username was ever used, deleted accounts included: usernames are not reused. */
    @Query(value = "SELECT EXISTS (SELECT 1 FROM arms_users WHERE username = :username)", nativeQuery = true)
    boolean isUsernameUsed(@Param("username") String username);

    /**
     * Whether a live user other than {@code selfId} already answers to this certifier
     * identifier: by their SARM identifier, or by their username when they have none.
     * Mirrors {@link edu.virginia.arms.service.CertifierIdentityService#identifierFor}.
     */
    @Query("select count(u) > 0 from User u where u.deletedAt is null and u.id <> :selfId "
            + "and (u.sarmIdentifier = :identifier or (u.sarmIdentifier is null and u.username = :identifier))")
    boolean isCertifierIdentifierTaken(@Param("identifier") String identifier, @Param("selfId") UUID selfId);

    /**
     * The enabled user who answers to a certifier identifier: the inverse of
     * {@link edu.virginia.arms.service.CertifierIdentityService#identifierFor}.
     */
    @Query("select u from User u where u.deletedAt is null and u.enabled = true "
            + "and (u.sarmIdentifier = :identifier or (u.sarmIdentifier is null and u.username = :identifier))")
    java.util.List<User> findByCertifierIdentifier(@Param("identifier") String identifier);

    /** Enabled campaign managers who have an email address. */
    @Query(value = "SELECT * FROM arms_users WHERE deleted_at IS NULL AND enabled = true "
            + "AND email IS NOT NULL AND email <> '' AND roles @> CAST('[\"CAMPAIGN_MANAGER\"]' AS jsonb) "
            + "ORDER BY username", nativeQuery = true)
    java.util.List<User> findCampaignManagersWithEmail();

    /**
     * Find an enabled, active user by username — the primary lookup for authentication.
     */
    Optional<User> findByUsernameAndEnabledTrueAndDeletedAtIsNull(String username);

    /**
     * Count active (non-deleted) users — used by admin seed logic.
     */
    long countByDeletedAtIsNull();

    /**
     * Find all active (non-deleted) users with pagination support.
     */
    org.springframework.data.domain.Page<User> findAllByDeletedAtIsNull(org.springframework.data.domain.Pageable pageable);

    /**
     * Find active users whose username or display name contains the search term,
     * ordered by display name then username. Supports pagination.
     */
    @Query("SELECT u FROM User u WHERE u.deletedAt IS NULL AND (" +
           "LOWER(u.username) LIKE LOWER(%:term%) OR LOWER(u.displayName) LIKE LOWER(%:term%) OR LOWER(u.email) LIKE LOWER(%:term%))")
    java.util.List<User> searchActiveUsers(@org.springframework.data.repository.query.Param("term") String term,
                                           org.springframework.data.domain.Sort sort);

    /**
     * Count active users matching the search term.
     */
    @Query("SELECT COUNT(u) FROM User u WHERE u.deletedAt IS NULL AND (" +
           "LOWER(u.username) LIKE LOWER(%:term%) OR LOWER(u.displayName) LIKE LOWER(%:term%) OR LOWER(u.email) LIKE LOWER(%:term%))")
    long countActiveUsersMatching(@org.springframework.data.repository.query.Param("term") String term);
}
