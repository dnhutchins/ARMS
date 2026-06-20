package edu.virginia.arms.repository;

import edu.virginia.arms.entity.Connector;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ConnectorRepository extends JpaRepository<Connector, UUID> {

    Optional<Connector> findByNameAndDeletedAtIsNull(String name);

    List<Connector> findByActiveTrueAndDeletedAtIsNull();

    long countByActiveTrueAndDeletedAtIsNull();

    /**
     * Count connectors of a specific discriminator type that are active.
     */
    @Query(value = "SELECT COUNT(*) FROM arms_connectors c "
            + "WHERE c.connector_type = :type "
            + "  AND c.is_active = true "
            + "  AND c.deleted_at IS NULL",
            nativeQuery = true)
    long countByConnectorTypeAndActiveTrueAndDeletedAtIsNull(@Param("type") String type);

    /**
     * Find all active connectors of a specific discriminator type.
     */
    @Query(value = "SELECT c.* FROM arms_connectors c "
            + "WHERE c.connector_type = :type "
            + "  AND c.is_active = true "
            + "  AND c.deleted_at IS NULL",
            nativeQuery = true)
    List<Connector> findByActiveTrueAndDeletedAtIsNullAndConnectorType(@Param("type") String type);
}
