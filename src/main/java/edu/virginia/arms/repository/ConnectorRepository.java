package edu.virginia.arms.repository;

import edu.virginia.arms.entity.Connector;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ConnectorRepository extends JpaRepository<Connector, UUID> {

    Optional<Connector> findByNameAndDeletedAtIsNull(String name);

    List<Connector> findByActiveTrueAndDeletedAtIsNull();

    long countByActiveTrueAndDeletedAtIsNull();
}
