package edu.virginia.arms.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.*;

/**
 * A specific execution of a Campaign.
 * Has a time window, state, and a collection of ScopeItems.
 */
@Entity
@Table(name = "arms_campaign_runs")
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CampaignRun extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "campaign_id", nullable = false)
    private Campaign campaign;

    @Column(name = "name", length = 255)
    private String name;

    /**
     * Auto-incrementing run number for display purposes.
     * Set by a database trigger on INSERT if null.
     */
    @Column(name = "run_number")
    private Integer runNumber;

    /**
     * Computed number of pending scope items (total - decided).
     * Not persisted — derived from totalItems and decidedItems.
     */
    @Transient
    public Integer getPendingItems() {
        int total = totalItems != null ? totalItems : 0;
        int decided = decidedItems != null ? decidedItems : 0;
        return total - decided;
    }

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "ended_at")
    private Instant endedAt;

    /**
     * State machine: pending, active, closed, archived
     */
    @Column(name = "state", nullable = false, length = 20)
    @Builder.Default
    private String state = "pending";

    /**
     * Total scope items discovered for this run.
     */
    @Column(name = "total_items")
    @Builder.Default
    private Integer totalItems = 0;

    /**
     * Number of items decided so far.
     */
    @Column(name = "decided_items")
    @Builder.Default
    private Integer decidedItems = 0;

    @OneToMany(mappedBy = "campaignRun", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("created_at ASC")
    @Builder.Default
    private List<ScopeItem> scopeItems = new ArrayList<>();

    public void start() {
        this.state = "active";
        this.startedAt = Instant.now();
    }

    public void close() {
        this.state = "closed";
        this.endedAt = Instant.now();
    }

    public void archive() {
        this.state = "archived";
    }

    public boolean isActive() {
        return "active".equals(state);
    }

    public boolean isPending() {
        return "pending".equals(state);
    }

    @PrePersist
    public void prePersist() {
        if (scopeItems == null) scopeItems = new ArrayList<>();
        if (decidedItems == null) decidedItems = 0;
        if (totalItems == null) totalItems = 0;
    }
}
