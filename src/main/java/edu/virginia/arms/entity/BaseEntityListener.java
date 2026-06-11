package edu.virginia.arms.entity;

import jakarta.persistence.PreUpdate;
import lombok.extern.slf4j.Slf4j;

import java.time.Instant;

/**
 * JPA lifecycle callback that auto-updates the updatedAt timestamp.
 */
@Slf4j
public class BaseEntityListener {

    @PreUpdate
    public void setUpdatedAt(BaseEntity entity) {
        if (entity.getUpdatedAt() == null) {
            entity.setUpdatedAt(Instant.now());
        }
    }
}
