package edu.virginia.arms.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Represents the delta between what's stored in ARMS and what the source system currently reports.
 * Used when re-reading scope items from a SARM source to surface changes before applying them.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ScopeItemDelta {

    /**
     * Items that exist in the source system but NOT in ARMS yet.
     */
    @Builder.Default
    private List<ScopeItemDeltaItem> newItems = List.of();

    /**
     * Items that exist in ARMS but NO LONGER in the source system.
     * These will be soft-deleted on confirmation.
     */
    @Builder.Default
    private List<ScopeItemDeltaItem> removedItems = List.of();

    /**
     * Items present in both ARMS and the source, but with field-level differences.
     * These will be updated on confirmation.
     */
    @Builder.Default
    private List<ScopeItemDeltaItem> changedItems = List.of();

    /**
     * Items present in both ARMS and the source with no differences.
     */
    @Builder.Default
    private List<ScopeItemDeltaItem> unchangedItems = List.of();

    /**
     * Total count of items that will change on confirmation.
     */
    public int getChangeCount() {
        return newItems.size() + removedItems.size() + changedItems.size();
    }

    /**
     * Returns true if there are no changes at all.
     */
    public boolean isUnchanged() {
        return newItems.isEmpty() && removedItems.isEmpty() && changedItems.isEmpty();
    }
}
