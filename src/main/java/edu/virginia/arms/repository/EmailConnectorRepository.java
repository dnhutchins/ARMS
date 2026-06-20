package edu.virginia.arms.repository;

import edu.virginia.arms.entity.EmailConnector;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface EmailConnectorRepository extends JpaRepository<EmailConnector, UUID> {

    Optional<EmailConnector> findByNameAndDeletedAtIsNull(String name);

    List<EmailConnector> findByActiveTrueAndDeletedAtIsNull();

    Optional<EmailConnector> findByIdAndDeletedAtIsNull(UUID id);
}
