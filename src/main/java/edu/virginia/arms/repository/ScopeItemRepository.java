package edu.virginia.arms.repository;

import org.springframework.data.jpa.repository.Modifying;
import edu.virginia.arms.entity.ScopeItem;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ScopeItemRepository extends JpaRepository<ScopeItem, UUID> {

    /** Pending, live items in a live campaign that has an active run. */
    String PENDING_FOR_CERTIFIER =
            "FROM ScopeItem si JOIN si.campaign c " +
            "WHERE si.assignedCertifierId = :certifierId AND si.status = 'pending' AND si.deletedAt IS NULL " +
            "AND c.active = true AND c.deletedAt IS NULL " +
            "AND EXISTS (SELECT cr.id FROM CampaignRun cr WHERE cr.campaign.id = c.id " +
            "AND cr.state = 'active' AND cr.deletedAt IS NULL)";

    /**
     * Items a certifier must act on now. Backs both the certifier UI and the Intercept Check,
     * so the two cannot disagree. Takes the certifier's Source System identifier, not the
     * ARMS login; see {@code CertifierIdentityService}.
     */
    @Query("SELECT si " + PENDING_FOR_CERTIFIER + " ORDER BY si.dueDate ASC")
    List<ScopeItem> findPendingForCertifier(@Param("certifierId") String certifierId);

    @Query(value = "SELECT si " + PENDING_FOR_CERTIFIER, countQuery = "SELECT COUNT(si) " + PENDING_FOR_CERTIFIER)
    Page<ScopeItem> findPendingForCertifier(@Param("certifierId") String certifierId, Pageable pageable);

    @Query("SELECT COUNT(si) FROM ScopeItem si WHERE si.campaign.id = :campaignId AND si.status = 'pending' AND si.deletedAt IS NULL")
    long countPendingByCampaignId(@Param("campaignId") UUID campaignId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE ScopeItem si SET si.dueDate = :dueDate WHERE si.campaign.id = :campaignId AND si.status = 'pending' AND si.deletedAt IS NULL")
    int setDueDateForPending(@Param("campaignId") UUID campaignId, @Param("dueDate") java.time.Instant dueDate);

    @Query("SELECT DISTINCT si FROM ScopeItem si JOIN si.campaign c JOIN c.runs cr " +
           "WHERE cr.state = 'active' AND si.status = 'pending' AND si.deletedAt IS NULL " +
           "AND si.dueDate IS NOT NULL AND si.dueDate <= :now " +
           "AND si.reminderCount < 3 " +
           "ORDER BY si.dueDate ASC")
    List<ScopeItem> findOverdueForReminders(@Param("now") java.time.Instant now);

    Optional<ScopeItem> findByIdAndDeletedAtIsNull(UUID id);

    List<ScopeItem> findByIdInAndDeletedAtIsNull(List<UUID> ids);

    @Query("SELECT COUNT(si) FROM ScopeItem si WHERE si.status = 'pending' AND si.deletedAt IS NULL")
    long countPendingForAttestation();

    @Query("SELECT COUNT(si) FROM ScopeItem si WHERE si.status = 'pending' AND si.deletedAt IS NULL " +
           "AND si.dueDate IS NOT NULL AND si.dueDate <= :now")
    long countOverdueItems(@Param("now") java.time.Instant now);

    @Query("SELECT si FROM ScopeItem si WHERE si.campaign.id = :campaignId AND si.deletedAt IS NULL")
    List<ScopeItem> findByCampaignId(@Param("campaignId") UUID campaignId);

    @Query("SELECT si FROM ScopeItem si WHERE si.campaign.id = :campaignId AND si.deletedAt IS NULL")
    Page<ScopeItem> findByCampaignId(@Param("campaignId") UUID campaignId, Pageable pageable);

    @Query("SELECT COUNT(si) FROM ScopeItem si WHERE si.campaign.id = :campaignId AND si.deletedAt IS NULL")
    long countByCampaignId(@Param("campaignId") UUID campaignId);

    @Query("SELECT si FROM ScopeItem si WHERE si.campaign.id = :campaignId AND si.status = :status AND si.deletedAt IS NULL")
    Page<ScopeItem> findByCampaignIdAndStatus(@Param("campaignId") UUID campaignId, @Param("status") String status, Pageable pageable);

    @Query("SELECT si FROM ScopeItem si WHERE si.campaign.id = :campaignId AND si.status = :status AND si.deletedAt IS NULL")
    List<ScopeItem> findByCampaignIdAndStatus(@Param("campaignId") UUID campaignId, @Param("status") String status);

    /** ScopeItem ids are unique per Source System (§3.3), so lookups are campaign-scoped. */
    @Query("SELECT si FROM ScopeItem si WHERE si.campaign.id = :campaignId AND si.sourceId = :sourceId AND si.deletedAt IS NULL")
    Optional<ScopeItem> findLiveBySourceId(@Param("campaignId") UUID campaignId, @Param("sourceId") String sourceId);

    /** Every row ever held for this source id, newest first, including soft-deleted ones. */
    @Query("SELECT si FROM ScopeItem si WHERE si.campaign.id = :campaignId AND si.sourceId = :sourceId ORDER BY si.updatedAt DESC")
    List<ScopeItem> findAllBySourceId(@Param("campaignId") UUID campaignId, @Param("sourceId") String sourceId);
}
