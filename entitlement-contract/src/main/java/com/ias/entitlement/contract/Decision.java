package com.ias.entitlement.contract;

import java.util.List;

/**
 * Immutable policy evaluation result returned by {@link EntitlementEvaluator}.
 */
public record Decision(
        boolean allowed,
        List<String> missing,
        String reason
) {
    public Decision {
        missing = missing == null ? List.of() : List.copyOf(missing);
        reason = reason == null ? "" : reason;
    }

    public static Decision allow(String reason) {
        return new Decision(true, List.of(), reason);
    }

    public static Decision deny(List<String> missing, String reason) {
        return new Decision(false, missing, reason);
    }
}
