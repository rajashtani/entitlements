package com.ias.entitlement.contract;

import java.util.List;

/**
 * Primary policy evaluation contract implemented by the compiled Kotlin DSL policy JAR
 * and loaded dynamically by {@code api-service}.
 */
@FunctionalInterface
public interface EntitlementEvaluator {

    Decision evaluate(CapabilityRequest request);

    /**
     * Semantic version identifier of the compiled policy mapping bundle.
     */
    default String mappingVersion() {
        return "unknown";
    }

    /**
     * All canonical capability keys registered in this policy mapping bundle.
     */
    default List<String> registeredCapabilities() {
        return List.of();
    }
}
