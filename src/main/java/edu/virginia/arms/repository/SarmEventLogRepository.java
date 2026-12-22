package edu.virginia.arms.repository;

import java.time.Instant;
import java.util.List;
import edu.virginia.arms.entity.SarmEventLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface SarmEventLogRepository extends JpaRepository<SarmEventLog, UUID> {

    boolean existsByConnectorIdAndEventId(UUID connectorId, String eventId);

    @Query("select e.id from SarmEventLog e where e.outcome = :outcome and e.receivedAt > :after "
            + "order by e.receivedAt asc")
    List<UUID> findIdsByOutcomeReceivedAfter(@Param("outcome") String outcome, @Param("after") Instant after);
}
