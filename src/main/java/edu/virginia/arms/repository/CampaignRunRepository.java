package edu.virginia.arms.repository;

import java.util.Optional;
import org.springframework.data.jpa.repository.Modifying;
import edu.virginia.arms.entity.CampaignRun;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface CampaignRunRepository extends JpaRepository<CampaignRun, UUID> {

    @Query("SELECT cr FROM CampaignRun cr WHERE cr.campaign.id = :campaignId AND cr.deletedAt IS NULL ORDER BY cr.startedAt DESC")
    Page<CampaignRun> findByCampaignId(@Param("campaignId") UUID campaignId, Pageable pageable);

    @Query("SELECT cr FROM CampaignRun cr WHERE cr.campaign.id = :campaignId AND cr.state = :state AND cr.deletedAt IS NULL")
    List<CampaignRun> findByCampaignIdAndState(@Param("campaignId") UUID campaignId, @Param("state") String state);

    @Query("SELECT cr FROM CampaignRun cr WHERE cr.state = :state AND cr.deletedAt IS NULL")
    Page<CampaignRun> findByState(@Param("state") String state, Pageable pageable);

    Optional<CampaignRun> findFirstByCampaignIdAndStateAndDeletedAtIsNullOrderByStartedAtDesc(UUID campaignId, String state);

    /** Recount decided items from the decisions recorded in this run. */
    @Modifying(flushAutomatically = true)
    @Query(value = "UPDATE arms_campaign_runs SET decided_items = "
            + "(SELECT COUNT(DISTINCT d.scope_item_id) FROM arms_decisions d "
            + "WHERE d.campaign_run_id = :runId AND d.deleted_at IS NULL) WHERE id = :runId",
            nativeQuery = true)
    int refreshDecidedCount(@Param("runId") UUID runId);

    @Query("SELECT COUNT(cr) FROM CampaignRun cr WHERE cr.campaign.id = :campaignId AND cr.state = 'active' AND cr.deletedAt IS NULL")
    long countActiveRunsByCampaignId(@Param("campaignId") UUID campaignId);

    @Query("SELECT cr FROM CampaignRun cr WHERE cr.state = :state AND cr.deletedAt IS NULL ORDER BY cr.startedAt DESC")
    Page<CampaignRun> findByStateAndDeletedAtIsNull(@Param("state") String state, Pageable pageable);
}
