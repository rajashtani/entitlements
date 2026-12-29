package com.ias.entitlement.contract;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Fine-grained MFE policy context resolved outside EEMS (Data Groups, feature flags,
 * Placing Dealer restrictions, and MFE-elevated external workflow actions).
 */
public record MfeContext(
        List<String> dataGroups,
        boolean allowsDirectIssuance,
        boolean placingDealerRestricted,
        Map<String, List<String>> elevatedActions
) {
    public MfeContext {
        dataGroups = dataGroups == null ? List.of() : List.copyOf(dataGroups);
        if (elevatedActions == null || elevatedActions.isEmpty()) {
            elevatedActions = Map.of();
        } else {
            Map<String, List<String>> copy = new LinkedHashMap<>();
            elevatedActions.forEach((module, actions) -> {
                if (module != null) {
                    copy.put(module, actions == null ? List.of() : List.copyOf(actions));
                }
            });
            elevatedActions = Collections.unmodifiableMap(copy);
        }
    }

    public static MfeContext empty() {
        return new MfeContext(List.of(), false, false, Map.of());
    }
}
