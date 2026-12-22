package edu.virginia.arms.repository;

import edu.virginia.arms.entity.Decision;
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
public interface DecisionRepository extends JpaRepository<Decision, UUID> {

    @Query("SELECT d FROM Decision d WHERE d.scopeItemId = :scopeItemId ORDER BY d.decidedAt DESC")
    List<Decision> findByScopeItemId(@Param("scopeItemId") UUID scopeItemId);

    Optional<Decision> findFirstByScopeItemIdOrderByDecidedAtDesc(UUID scopeItemId);

    Page<Decision> findByCampaignRunIdOrderByDecidedAtDesc(UUID campaignRunId, Pageable pageable);

    long countByScopeItemId(UUID scopeItemId);

    @Query("SELECT d FROM Decision d WHERE d.campaignId = :campaignId ORDER BY d.decidedAt DESC")
    Page<Decision> findByCampaignId(@Param("campaignId") UUID campaignId, Pageable pageable);

    @Query("SELECT d FROM Decision d WHERE d.certifierId = :certifierId ORDER BY d.decidedAt DESC")
    Page<Decision> findByCertifierId(@Param("certifierId") String certifierId, Pageable pageable);

    Optional<Decision> findByIdempotencyKey(@Param("idempotencyKey") String idempotencyKey);

    @Query("SELECT d.decision, COUNT(d) FROM Decision d WHERE d.scopeItemId IN :scopeItemIds GROUP BY d.decision")
    List<Object[]> countDecisionsByType(@Param("scopeItemIds") List<UUID> scopeItemIds);
}
