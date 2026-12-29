package com.ias.entitlement.mappings.dsl

import com.ias.entitlement.contract.CapabilityRequest
import com.ias.entitlement.contract.Decision
import com.ias.entitlement.contract.EemsPayload
import com.ias.entitlement.contract.MfeContext
import com.ias.entitlement.contract.UserProfile

@DslMarker
annotation class EntitlementDslMarker

data class CapabilityDescriptor(
    val key: String,
    val category: String,
    val description: String
)

internal data class Check(
    val requirement: String,
    val failureReason: String,
    val predicate: (CapabilityRequest) -> Boolean
)

class CapabilityRule internal constructor(
    val descriptor: CapabilityDescriptor,
    private val checks: List<Check>
) {
    fun evaluate(request: CapabilityRequest, mappingVersion: String): Decision {
        val missing = mutableListOf<String>()
        val reasons = mutableListOf<String>()

        for (check in checks) {
            if (!check.predicate(request)) {
                missing += check.requirement
                reasons += check.failureReason
            }
        }

        return if (missing.isEmpty()) {
            Decision.allow("Allowed: ${descriptor.key}", mappingVersion)
        } else {
            Decision.deny(missing, reasons.joinToString("; "), mappingVersion)
        }
    }
}

@EntitlementDslMarker
class CapabilityRuleBuilder(
    private val key: String,
    private val category: String,
    private val description: String
) {
    private val checks = mutableListOf<Check>()

    fun featureFlag(flagName: String, enabled: Boolean, reason: String) {
        checks += Check(
            requirement = "feature_flag:$flagName",
            failureReason = reason,
            predicate = { enabled }
        )
    }

    fun whenProfile(
        requirement: String,
        failureReason: String = "Profile requirement not satisfied: $requirement",
        predicate: (UserProfile) -> Boolean
    ) {
        checks += Check(requirement, failureReason) { predicate(it.profile()) }
    }

    fun whenEntitlement(
        requirement: String,
        failureReason: String = "EEMS entitlement requirement not satisfied: $requirement",
        predicate: (EemsPayload) -> Boolean
    ) {
        checks += Check(requirement, failureReason) { predicate(it.eems()) }
    }

    fun whenMfe(
        requirement: String,
        failureReason: String = "MFE context requirement not satisfied: $requirement",
        predicate: (MfeContext) -> Boolean
    ) {
        checks += Check(requirement, failureReason) { predicate(it.mfe()) }
    }

    fun whenRequest(
        requirement: String,
        failureReason: String = "Policy requirement not satisfied: $requirement",
        predicate: (CapabilityRequest) -> Boolean
    ) {
        checks += Check(requirement, failureReason, predicate)
    }

    internal fun build(): CapabilityRule =
        CapabilityRule(CapabilityDescriptor(key, category, description), checks.toList())
}

@EntitlementDslMarker
class MappingsBuilder(private val version: String) {
    private val rules = LinkedHashMap<String, CapabilityRule>()

    fun capability(
        key: String,
        category: String = "general",
        description: String = "",
        block: CapabilityRuleBuilder.() -> Unit
    ) {
        require(!rules.containsKey(key)) { "Duplicate capability registration: $key" }
        val builder = CapabilityRuleBuilder(key, category, description)
        builder.block()
        rules[key] = builder.build()
    }

    internal fun build(): PolicyEngine = PolicyEngine(version, rules.toMap())
}

class PolicyEngine internal constructor(
    val version: String,
    private val rules: Map<String, CapabilityRule>
) {
    fun evaluate(request: CapabilityRequest): Decision {
        val rule = rules[request.capability()]
            ?: return Decision.deny(
                listOf("capability:${request.capability()}"),
                "Unknown capability: ${request.capability()}",
                version
            )
        return rule.evaluate(request, version)
    }

    fun descriptors(): List<CapabilityDescriptor> = rules.values.map { it.descriptor }

    fun registeredKeys(): List<String> = rules.keys.toList()
}

fun entitlementMappings(version: String, block: MappingsBuilder.() -> Unit): PolicyEngine {
    val builder = MappingsBuilder(version)
    builder.block()
    return builder.build()
}

// --- EEMS & MFE helper extensions (zero reflection) ---

fun EemsPayload.headerString(key: String): String? =
    headers()[key]?.toString()?.takeIf { it.isNotBlank() }

fun EemsPayload.headerList(key: String): List<String> {
    val raw = headers()[key] ?: return emptyList()
    return when (raw) {
        is Collection<*> -> raw.mapNotNull { it?.toString()?.takeIf { s -> s.isNotBlank() } }
        is String -> if (raw.isBlank()) emptyList() else listOf(raw)
        else -> listOf(raw.toString())
    }
}

fun EemsPayload.userType(): String? = headerString("UserType")
fun EemsPayload.functionalUnit(): String? = headerString("FunctionalUnit")
fun EemsPayload.externalFirm(): String? = headerString("ExternalFirm")
fun EemsPayload.role(): String? = headerString("Role")
fun EemsPayload.groups(): List<String> = headerList("Groups")

fun EemsPayload.isInternal(): Boolean = userType().equals("Internal", ignoreCase = true)
fun EemsPayload.isExternal(): Boolean = userType().equals("External", ignoreCase = true)

fun EemsPayload.hasModule(module: String): Boolean =
    entitlements().containsKey(module) && !entitlements()[module].isNullOrEmpty()

fun EemsPayload.hasAction(module: String, action: String): Boolean =
    entitlements()[module]?.any { it.equals(action, ignoreCase = true) } == true

fun MfeContext.hasElevatedAction(module: String, action: String): Boolean =
    elevatedActions()[module]?.any { it.equals(action, ignoreCase = true) } == true
