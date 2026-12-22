package edu.virginia.arms.repository;

import edu.virginia.arms.entity.CommunicationLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface CommunicationLogRepository extends JpaRepository<CommunicationLog, UUID> {

    @Query("SELECT cl FROM CommunicationLog cl WHERE cl.campaignId = :campaignId ORDER BY cl.sentAt DESC")
    Page<CommunicationLog> findByCampaignId(@Param("campaignId") UUID campaignId, Pageable pageable);

    @Query("SELECT cl FROM CommunicationLog cl WHERE cl.campaignRunId = :runId ORDER BY cl.sentAt DESC")
    java.util.List<CommunicationLog> findByCampaignRunId(@Param("runId") UUID runId);

    @Query("SELECT cl FROM CommunicationLog cl WHERE cl.scopeItemId = :scopeItemId ORDER BY cl.sentAt DESC")
    Page<CommunicationLog> findByScopeItemId(@Param("scopeItemId") UUID scopeItemId, Pageable pageable);
}
