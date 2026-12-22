package edu.virginia.arms.repository;

import java.time.Instant;
import java.util.List;
import edu.virginia.arms.entity.SarmEventLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface SarmEventLogRepository extends JpaRepository<SarmEventLog, UUID> {

    boolean existsByConnectorIdAndEventId(UUID connectorId, String eventId);

    List<SarmEventLog> findTop100ByOutcomeAndReceivedAtAfterOrderByReceivedAtAsc(String outcome, Instant after);
}
