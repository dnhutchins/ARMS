package edu.virginia.arms.repository;

import edu.virginia.arms.entity.RemediationDispatch;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface RemediationDispatchRepository extends JpaRepository<RemediationDispatch, UUID> {

    @Query("SELECT rd FROM RemediationDispatch rd WHERE rd.campaignId = :campaignId ORDER BY rd.dispatchedAt DESC")
    Page<RemediationDispatch> findByCampaignId(@Param("campaignId") UUID campaignId, Pageable pageable);

    @Query("SELECT rd FROM RemediationDispatch rd WHERE rd.scopeItemId = :scopeItemId ORDER BY rd.dispatchedAt DESC")
    Page<RemediationDispatch> findByScopeItemId(@Param("scopeItemId") UUID scopeItemId, Pageable pageable);

    @Query("SELECT rd FROM RemediationDispatch rd WHERE rd.status = 'pending' OR rd.status = 'dispatched' ORDER BY rd.dispatchedAt ASC")
    Page<RemediationDispatch> findPendingOrDispatched(Pageable pageable);
}
