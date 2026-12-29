package com.ias.entitlement.contract;

import java.util.List;
import java.util.Objects;

/**
 * Immutable policy evaluation result returned by {@link EntitlementEvaluator}.
 */
public record Decision(
        boolean allowed,
        List<String> missing,
        String reason,
        String mappingVersion
) {
    public Decision {
        missing = missing == null ? List.of() : List.copyOf(missing);
        reason = reason == null ? "" : reason;
        mappingVersion = Objects.requireNonNullElse(mappingVersion, "unknown");
    }

    public static Decision allow(String reason, String mappingVersion) {
        return new Decision(true, List.of(), reason, mappingVersion);
    }

    public static Decision deny(List<String> missing, String reason, String mappingVersion) {
        return new Decision(false, missing, reason, mappingVersion);
    }
}
