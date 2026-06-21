package edu.virginia.arms.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * Represents a single scope item in a delta comparison between the source system and ARMS.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ScopeItemDeltaItem {

    /**
     * Unique identifier from the source system.
     */
    private String sourceId;

    /**
     * Human-readable subject label.
     */
    private String subjectLabel;

    /**
     * Subject ID from the source system.
     */
    private String subjectId;

    /**
     * Resource label (grouping).
     */
    private String resourceLabel;

    /**
     * Resource ID (grouping).
     */
    private String resourceId;

    /**
     * Suggested certifier from the source.
     */
    private String certifierHint;

    /**
     * Current local status (for changed/removed items).
     */
    private String localStatus;

    /**
     * Current local decision (for changed/removed items).
     */
    private String localDecision;

    /**
     * Context data from the source system.
     */
    private Map<String, Object> sourceContextData;

    /**
     * Field-level deltas for changed items.
     * Key = field name, value = object with "old" and "new" values.
     */
    private Map<String, FieldDelta> fieldChanges;

    /**
     * Decision options from the source.
     */
    private List<SarmScopeItem.SarmDecisionOption> sourceDecisionOptions;

    /**
     * Represents a single field change between local and source.
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class FieldDelta {
        private String field;
        private Object oldValue;
        private Object newValue;

        @Override
        public String toString() {
            return oldValue + " → " + newValue;
        }
    }
}
