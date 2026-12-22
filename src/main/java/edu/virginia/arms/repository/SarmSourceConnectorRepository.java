package edu.virginia.arms.repository;

import edu.virginia.arms.entity.SarmSourceConnector;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface SarmSourceConnectorRepository extends JpaRepository<SarmSourceConnector, UUID> {

    Optional<SarmSourceConnector> findByNameAndDeletedAtIsNull(String name);

    List<SarmSourceConnector> findByActiveTrueAndDeletedAtIsNull();

    Optional<SarmSourceConnector> findByEventTokenHashAndDeletedAtIsNull(String eventTokenHash);

    long countByActiveTrueAndDeletedAtIsNull();
}
