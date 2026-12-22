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

    String LIVE_CAMPAIGN = "cr.deletedAt IS NULL AND cr.campaign.active = true AND cr.campaign.deletedAt IS NULL";

    /** Pending runs the scheduler should open: scheduled, with a start date that has arrived. */
    @Query("SELECT cr FROM CampaignRun cr WHERE cr.state = 'pending' AND cr.autoSchedule = true "
            + "AND cr.startDate IS NOT NULL AND cr.startDate <= :today AND " + LIVE_CAMPAIGN
            + " ORDER BY cr.startDate ASC, cr.createdAt ASC")
    List<CampaignRun> findDueToOpen(@Param("today") java.time.LocalDate today);

    /** Active runs the scheduler should close: scheduled, with an end date that has passed. */
    @Query("SELECT cr FROM CampaignRun cr WHERE cr.state = 'active' AND cr.autoSchedule = true "
            + "AND cr.endDate IS NOT NULL AND cr.endDate < :today AND cr.deletedAt IS NULL")
    List<CampaignRun> findDueToClose(@Param("today") java.time.LocalDate today);

    /** Every open run, for launch notices and reminders. */
    @Query("SELECT cr FROM CampaignRun cr WHERE cr.state = 'active' AND " + LIVE_CAMPAIGN)
    List<CampaignRun> findAllActive();

    @Query("SELECT COUNT(cr) FROM CampaignRun cr WHERE cr.campaign.id = :campaignId AND cr.state = 'active' AND cr.deletedAt IS NULL")
    long countActiveRunsByCampaignId(@Param("campaignId") UUID campaignId);

    @Query("SELECT cr FROM CampaignRun cr WHERE cr.state = :state AND cr.deletedAt IS NULL ORDER BY cr.startedAt DESC")
    Page<CampaignRun> findByStateAndDeletedAtIsNull(@Param("state") String state, Pageable pageable);
}
