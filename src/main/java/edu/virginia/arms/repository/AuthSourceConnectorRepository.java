package edu.virginia.arms.repository;

import edu.virginia.arms.entity.AuthSourceConnector;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface AuthSourceConnectorRepository extends JpaRepository<AuthSourceConnector, UUID> {

    Optional<AuthSourceConnector> findByNameAndDeletedAtIsNull(String name);

    List<AuthSourceConnector> findByActiveTrueAndDeletedAtIsNull();

    Optional<AuthSourceConnector> findByIdAndDeletedAtIsNull(UUID id);
}
