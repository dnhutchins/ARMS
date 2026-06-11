package edu.virginia.arms.repository;

import edu.virginia.arms.entity.Campaign;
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
public interface CampaignRepository extends JpaRepository<Campaign, UUID> {

    Page<Campaign> findByActiveTrueAndDeletedAtIsNull(Pageable pageable);

    Page<Campaign> findByActiveTrueAndDeletedAtIsNullAndCampaignType(String campaignType, Pageable pageable);

    @Query("SELECT c FROM Campaign c WHERE c.active = true AND c.deletedAt IS NULL " +
           "AND c.nextRunDate <= :date ORDER BY c.nextRunDate ASC")
    List<Campaign> findDueCampaigns(@Param("date") java.time.LocalDate date);

    Optional<Campaign> findByNameAndDeletedAtIsNull(String name);

    long countByActiveTrueAndDeletedAtIsNull();
}
