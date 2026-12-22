package edu.virginia.arms.repository;

import java.util.List;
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

    /** Dispatches awaiting confirmation for a Decision id, through one connector (§5.4). */
    @Query("SELECT rd FROM RemediationDispatch rd WHERE rd.connectorId = :connectorId AND rd.wireDecisionId = :decisionId "
            + "AND rd.status = 'dispatched' ORDER BY rd.dispatchedAt DESC")
    List<RemediationDispatch> findOpenByDecision(@Param("connectorId") UUID connectorId, @Param("decisionId") String decisionId);

    /** The same, when the event carries only the ScopeItem id. */
    @Query("SELECT rd FROM RemediationDispatch rd WHERE rd.connectorId = :connectorId AND rd.sourceScopeItemId = :scopeItemId "
            + "AND rd.status = 'dispatched' ORDER BY rd.dispatchedAt DESC")
    List<RemediationDispatch> findOpenByScopeItem(@Param("connectorId") UUID connectorId, @Param("scopeItemId") String scopeItemId);

    /**
     * Dispatches written before V13 with no Decision id to match on. A completion that names
     * a Decision id may fall back to these, and only these, by ScopeItem id.
     */
    @Query("SELECT rd FROM RemediationDispatch rd WHERE rd.connectorId = :connectorId AND rd.sourceScopeItemId = :scopeItemId "
            + "AND rd.wireDecisionId IS NULL AND rd.status = 'dispatched' ORDER BY rd.dispatchedAt DESC")
    List<RemediationDispatch> findOpenLegacyByScopeItem(@Param("connectorId") UUID connectorId,
                                                        @Param("scopeItemId") String scopeItemId);

    @Query("SELECT rd FROM RemediationDispatch rd WHERE rd.status = 'pending' OR rd.status = 'dispatched' ORDER BY rd.dispatchedAt ASC")
    Page<RemediationDispatch> findPendingOrDispatched(Pageable pageable);
}
