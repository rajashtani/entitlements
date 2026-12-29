package com.ias.entitlement.contract;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Coarse-grained EEMS entitlement payload containing header attributes
 * ({@code UserType}, {@code FunctionalUnit}, {@code ExternalFirm}, {@code Region},
 * {@code Application}, {@code Product}, {@code Role}, {@code Groups})
 * and per-module action lists ({@code Module -> Actions}).
 */
public record EemsPayload(
        Map<String, Object> headers,
        Map<String, List<String>> entitlements
) {
    public EemsPayload {
        if (headers == null || headers.isEmpty()) {
            headers = Map.of();
        } else {
            Map<String, Object> copy = new LinkedHashMap<>();
            headers.forEach((k, v) -> {
                if (k != null) {
                    if (v instanceof List<?> list) {
                        copy.put(k, List.copyOf(list));
                    } else {
                        copy.put(k, v);
                    }
                }
            });
            headers = Collections.unmodifiableMap(copy);
        }

        if (entitlements == null || entitlements.isEmpty()) {
            entitlements = Map.of();
        } else {
            Map<String, List<String>> copy = new LinkedHashMap<>();
            entitlements.forEach((module, actions) -> {
                if (module != null) {
                    copy.put(module, actions == null ? List.of() : List.copyOf(actions));
                }
            });
            entitlements = Collections.unmodifiableMap(copy);
        }
    }

    public static EemsPayload empty() {
        return new EemsPayload(Map.of(), Map.of());
    }
}
