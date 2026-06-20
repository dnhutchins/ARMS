package edu.virginia.arms.repository;

import edu.virginia.arms.entity.CertifierSourceConnector;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface CertifierSourceConnectorRepository extends JpaRepository<CertifierSourceConnector, UUID> {

    Optional<CertifierSourceConnector> findByNameAndDeletedAtIsNull(String name);

    List<CertifierSourceConnector> findByActiveTrueAndDeletedAtIsNull();

    Optional<CertifierSourceConnector> findByIdAndDeletedAtIsNull(UUID id);
}
