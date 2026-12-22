package edu.virginia.arms.service;

import edu.virginia.arms.entity.ScopeItem;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Presents an item the way its Source System declared it: its options in its order, under its
 * labels, with its prompt (§3.3.1). ARMS adds no vocabulary of its own.
 */
public final class DecisionOptions {

    private DecisionOptions() {
    }

    /** Value to label, in the Source System's order. */
    public static Map<String, String> labels(ScopeItem item) {
        Object stored = internal(item, "_decisionOptionLabels");
        Map<?, ?> declared = stored instanceof Map<?, ?> map ? map : Map.of();
        Map<String, String> labels = new LinkedHashMap<>();
        for (String value : item.getDecisionOptions() != null ? item.getDecisionOptions() : List.<String>of()) {
            Object label = declared.get(value);
            labels.put(value, label != null ? label.toString() : value);
        }
        return labels;
    }

    public static String prompt(ScopeItem item) {
        Object prompt = internal(item, "_decisionPrompt");
        return prompt != null ? prompt.toString() : null;
    }

    /** The source's contextData for display, without ARMS's own underscore-prefixed keys. */
    public static Map<String, Object> context(ScopeItem item) {
        Map<String, Object> visible = new LinkedHashMap<>();
        if (item.getContextData() != null) {
            item.getContextData().forEach((key, value) -> {
                if (!key.startsWith("_")) {
                    visible.put(key, value);
                }
            });
        }
        return visible;
    }

    private static Object internal(ScopeItem item, String key) {
        return item.getContextData() != null ? item.getContextData().get(key) : null;
    }
}
