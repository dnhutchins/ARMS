package edu.virginia.arms.repository;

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

    @Query("SELECT si FROM ScopeItem si WHERE si.assignedCertifierId = :certifierId AND si.status = 'pending' AND si.deletedAt IS NULL")
    Page<ScopeItem> findByCertifierAndPending(@Param("certifierId") String certifierId, Pageable pageable);

    @Query("SELECT DISTINCT si FROM ScopeItem si JOIN si.campaign c JOIN c.runs cr " +
           "WHERE cr.state = 'active' AND si.subjectId = :subjectId AND si.deletedAt IS NULL")
    List<ScopeItem> findBySubjectIdAndActiveRun(@Param("subjectId") String subjectId);

    @Query("SELECT DISTINCT si FROM ScopeItem si JOIN si.campaign c JOIN c.runs cr " +
           "WHERE cr.state = 'active' AND si.deletedAt IS NULL " +
           "AND (si.assignedCertifierId = :eppn OR si.certifierHint = :eppn) ORDER BY si.dueDate ASC")
    List<ScopeItem> findPendingForUser(@Param("eppn") String eppn);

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

    Optional<ScopeItem> findBySourceIdAndDeletedAtIsNull(@Param("sourceId") String sourceId);

    /**
     * Find by source id regardless of soft-delete state. Used to resurrect a
     * previously soft-deleted item during re-sync instead of inserting a duplicate
     * (which would violate the source_id unique index).
     */
    Optional<ScopeItem> findBySourceId(@Param("sourceId") String sourceId);
}
