package com.ias.entitlement.mappings

import com.ias.entitlement.contract.CapabilityRequest
import com.ias.entitlement.contract.Decision
import com.ias.entitlement.contract.EntitlementEvaluator

/**
 * ServiceLoader-discoverable {@link EntitlementEvaluator} backed by the compiled Kotlin DSL policy engine.
 */
class CompiledEntitlementEvaluator : EntitlementEvaluator {

    override fun evaluate(request: CapabilityRequest): Decision =
        IasPhase1Mappings.engine.evaluate(request)

    override fun mappingVersion(): String = IasPhase1Mappings.MAPPING_VERSION

    override fun registeredCapabilities(): List<String> =
        IasPhase1Mappings.engine.registeredKeys()
}
