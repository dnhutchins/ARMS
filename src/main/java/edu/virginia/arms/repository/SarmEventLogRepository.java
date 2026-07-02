package edu.virginia.arms.repository;

import edu.virginia.arms.entity.SarmEventLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface SarmEventLogRepository extends JpaRepository<SarmEventLog, UUID> {

    boolean existsByEventId(String eventId);

    Optional<SarmEventLog> findByEventId(String eventId);
}
