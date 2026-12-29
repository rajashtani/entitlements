package com.ias.entitlement.mappings

import com.ias.entitlement.contract.EemsPayload
import com.ias.entitlement.mappings.dsl.PolicyEngine
import com.ias.entitlement.mappings.dsl.entitlementMappings
import com.ias.entitlement.mappings.dsl.functionalUnit
import com.ias.entitlement.mappings.dsl.groups
import com.ias.entitlement.mappings.dsl.hasAction
import com.ias.entitlement.mappings.dsl.hasElevatedAction
import com.ias.entitlement.mappings.dsl.hasModule
import com.ias.entitlement.mappings.dsl.isExternal
import com.ias.entitlement.mappings.dsl.isInternal
import com.ias.entitlement.mappings.dsl.role

/**
 * Compiled IAS Phase 1 entitlement policy rules aligned with:
 * - EEMS Data Model Specification v2.4
 * - Unified Portal Navigation Architecture (IAS)
 * - Two-layer EEMS vs. MFE capability split
 */
object IasPhase1Mappings {
    const val MAPPING_VERSION = "ias-phase1-v2.4.0"

    private val ADMIN_MENU_ROLES = setOf("MFE_ADMIN_BIZ", "MFE_ADMIN_GIDA", "MFE_ADMIN_EXT", "IT_SUPPORT_RO")
    private val ADMIN_WRITE_ROLES = setOf("MFE_ADMIN_BIZ", "MFE_ADMIN_GIDA", "MFE_ADMIN_EXT")

    // EEMS v2.4 Section 5: MFE-delegable action ceilings per external EEMS Group
    private val GROUP_MFE_CEILINGS: Map<String, Set<String>> = mapOf(
        "debt_issuance_ext" to setOf("Create", "Modify", "Delete", "Check_L1", "Check_L2", "Export"),
        "external_portal_access" to setOf("Export")
    )

    private data class ModuleBinding(
        val slug: String,
        val eemsModule: String,
        val phase1Enabled: Boolean = true,
        val isAdminModule: Boolean = false
    )

    private val MODULES = listOf(
        ModuleBinding("dashboards", "Dashboards"),
        ModuleBinding("issuance", "Issuance_Mgmt"),
        ModuleBinding("trade-settlement", "Trade_Settlement_Mgmt"),
        ModuleBinding("payments", "Payments"),
        ModuleBinding("corporate-actions", "Corporate_Actions", phase1Enabled = false),
        ModuleBinding("ledger", "Ledger"),
        ModuleBinding("reconciliation", "Reconciliation", phase1Enabled = false),
        ModuleBinding("reports", "Reports"),
        ModuleBinding("admin", "MFE_Admin", isAdminModule = true)
    )

    private val ACTIONS = listOf(
        "view" to "View",
        "create" to "Create",
        "modify" to "Modify",
        "delete" to "Delete",
        "check_l1" to "Check_L1",
        "check_l2" to "Check_L2",
        "export" to "Export",
        "admin" to "Admin"
    )

    val engine: PolicyEngine = entitlementMappings(MAPPING_VERSION) {
        // ==================== MENUS ====================

        capability(
            key = IasCapabilities.MENU_DASHBOARD,
            category = "menu",
            description = "Dashboard / Work Queue (Dashboards)"
        ) {
            whenEntitlement(
                requirement = "eems:module:Dashboards",
                failureReason = "Missing EEMS module Dashboards"
            ) { it.hasModule("Dashboards") && !it.isGidaAdmin() }
        }

        capability(
            key = IasCapabilities.MENU_ISSUANCE_PROGRAMS,
            category = "menu",
            description = "Issuance & Asset Servicing -> Programs & Issuance (Issuance_Mgmt)"
        ) {
            whenEntitlement(
                requirement = "eems:module:Issuance_Mgmt",
                failureReason = "Missing EEMS module Issuance_Mgmt"
            ) { it.hasModule("Issuance_Mgmt") && !it.isGidaAdmin() }
        }

        capability(
            key = IasCapabilities.MENU_ISSUANCE_DIRECT,
            category = "menu",
            description = "Issuance & Asset Servicing -> Direct Issuance (ISIN/CUSIP Requests)"
        ) {
            whenEntitlement(
                requirement = "eems:module:Issuance_Mgmt",
                failureReason = "Missing EEMS module Issuance_Mgmt"
            ) { it.hasModule("Issuance_Mgmt") && !it.isGidaAdmin() }

            whenRequest(
                requirement = "direct_issuance:OPERATIONS_or_mfe.allowsDirectIssuance",
                failureReason = "Direct Issuance requires FunctionalUnit OPERATIONS or an MFE Data Group with allowsDirectIssuance=true"
            ) { req ->
                req.eems().functionalUnit().equals("OPERATIONS", ignoreCase = true) ||
                    req.mfe().allowsDirectIssuance()
            }
        }

        capability(
            key = IasCapabilities.MENU_TRADE_SETTLEMENT,
            category = "menu",
            description = "Issuance & Asset Servicing -> Trade & Settlement (Trade_Settlement_Mgmt)"
        ) {
            whenEntitlement(
                requirement = "eems:module:Trade_Settlement_Mgmt",
                failureReason = "Missing EEMS module Trade_Settlement_Mgmt"
            ) { it.hasModule("Trade_Settlement_Mgmt") && !it.isGidaAdmin() }
        }

        capability(
            key = IasCapabilities.MENU_PAYMENTS,
            category = "menu",
            description = "Issuance & Asset Servicing -> Payments & Rates (Payments)"
        ) {
            whenEntitlement(
                requirement = "eems:module:Payments",
                failureReason = "Missing EEMS module Payments"
            ) { it.hasModule("Payments") && !it.isGidaAdmin() }
        }

        capability(
            key = IasCapabilities.MENU_CORPORATE_ACTIONS,
            category = "menu",
            description = "Issuance & Asset Servicing -> Corporate Actions (Feature-flagged OFF in Phase 1)"
        ) {
            featureFlag(
                flagName = "ias_phase2_corporate_actions",
                enabled = false,
                reason = "Corporate_Actions is feature-flagged OFF for IAS Phase 1 (scheduled for Phase 2)"
            )
        }

        capability(
            key = IasCapabilities.MENU_LEDGER,
            category = "menu",
            description = "Issuance & Asset Servicing -> Ledger (Balances & Positions for external users)"
        ) {
            whenEntitlement(
                requirement = "eems:module:Ledger",
                failureReason = "Missing EEMS module Ledger"
            ) { it.hasModule("Ledger") && !it.isGidaAdmin() }
        }

        capability(
            key = IasCapabilities.MENU_RECONCILIATION,
            category = "menu",
            description = "Issuance & Asset Servicing -> Reconciliation (Feature-flagged OFF in Phase 1)"
        ) {
            featureFlag(
                flagName = "ias_phase2_reconciliation",
                enabled = false,
                reason = "Reconciliation is feature-flagged OFF for IAS Phase 1"
            )
        }

        capability(
            key = IasCapabilities.MENU_REPORTS,
            category = "menu",
            description = "Issuance & Asset Servicing -> Reports & Documents (Reports)"
        ) {
            whenEntitlement(
                requirement = "eems:module:Reports",
                failureReason = "Missing EEMS module Reports"
            ) { it.hasModule("Reports") && !it.isGidaAdmin() }
        }

        capability(
            key = IasCapabilities.MENU_ADMIN,
            category = "menu",
            description = "Administration -> User & Role Management (MFE_Admin)"
        ) {
            whenEntitlement(
                requirement = "eems:module:MFE_Admin",
                failureReason = "Missing EEMS module MFE_Admin"
            ) { it.hasModule("MFE_Admin") }

            whenEntitlement(
                requirement = "eems:role:MFE_ADMIN_or_IT_SUPPORT_RO",
                failureReason = "Requires Role MFE_ADMIN_BIZ, MFE_ADMIN_GIDA, MFE_ADMIN_EXT, or IT_SUPPORT_RO"
            ) { it.role()?.uppercase() in ADMIN_MENU_ROLES }
        }

        // ==================== FEATURES ====================

        capability(
            key = IasCapabilities.FEATURE_MANUAL_TRADE,
            category = "feature",
            description = "Manual Trade entry (strictly External Role: DEALER)"
        ) {
            whenEntitlement(
                requirement = "eems:userType:External",
                failureReason = "Manual Trade is hidden for Internal users"
            ) { it.isExternal() }

            whenEntitlement(
                requirement = "eems:role:DEALER",
                failureReason = "Manual Trade is restricted strictly to Role: DEALER"
            ) { it.role().equals("DEALER", ignoreCase = true) }

            whenEntitlement(
                requirement = "eems:module:Issuance_Mgmt",
                failureReason = "Missing EEMS module Issuance_Mgmt"
            ) { it.hasModule("Issuance_Mgmt") }
        }

        capability(
            key = IasCapabilities.FEATURE_PLACING_DEALER_PAYMENT_RESTRICTED,
            category = "feature",
            description = "Placing Dealer payment visibility restriction active"
        ) {
            whenEntitlement(
                requirement = "eems:role:DEALER",
                failureReason = "Placing Dealer payment restriction applies only to Role: DEALER"
            ) { it.role().equals("DEALER", ignoreCase = true) }

            whenEntitlement(
                requirement = "eems:module:Payments",
                failureReason = "Missing EEMS module Payments"
            ) { it.hasModule("Payments") }

            whenMfe(
                requirement = "mfe:placingDealerRestricted=true",
                failureReason = "MFE Data Group does not mark this dealer as placingDealerRestricted"
            ) { it.placingDealerRestricted() }
        }

        // ==================== ACTIONS ====================

        for (module in MODULES) {
            for ((actionSlug, eemsAction) in ACTIONS) {
                val capKey = IasCapabilities.actionKey(module.slug, actionSlug)

                capability(
                    key = capKey,
                    category = "action",
                    description = "Action $eemsAction on ${module.eemsModule}"
                ) {
                    if (!module.phase1Enabled) {
                        featureFlag(
                            flagName = "ias_phase2_${module.slug.replace('-', '_')}",
                            enabled = false,
                            reason = "${module.eemsModule} is feature-flagged OFF for IAS Phase 1"
                        )
                        return@capability
                    }

                    if (module.isAdminModule) {
                        whenEntitlement(
                            requirement = "eems:module:MFE_Admin",
                            failureReason = "Missing EEMS module MFE_Admin"
                        ) { it.hasModule("MFE_Admin") }

                        when (actionSlug) {
                            "admin" -> {
                                whenEntitlement(
                                    requirement = "eems:role:MFE_ADMIN",
                                    failureReason = "Admin action requires MFE_ADMIN_BIZ, MFE_ADMIN_GIDA, or MFE_ADMIN_EXT (IT_SUPPORT_RO is read-only)"
                                ) { it.role()?.uppercase() in ADMIN_WRITE_ROLES }

                                whenEntitlement(
                                    requirement = "eems:action:MFE_Admin:Admin",
                                    failureReason = "Missing EEMS action Admin on MFE_Admin"
                                ) { it.hasAction("MFE_Admin", "Admin") }
                            }

                            "view" -> {
                                whenEntitlement(
                                    requirement = "eems:role:MFE_ADMIN_or_IT_SUPPORT_RO",
                                    failureReason = "MFE_Admin view requires MFE_ADMIN_BIZ, MFE_ADMIN_GIDA, MFE_ADMIN_EXT, or IT_SUPPORT_RO"
                                ) { it.role()?.uppercase() in ADMIN_MENU_ROLES }

                                whenEntitlement(
                                    requirement = "eems:action:MFE_Admin:View_or_Admin",
                                    failureReason = "Missing EEMS action View or Admin on MFE_Admin"
                                ) { it.hasAction("MFE_Admin", "View") || it.hasAction("MFE_Admin", "Admin") }
                            }

                            else -> {
                                whenEntitlement(
                                    requirement = "eems:action:MFE_Admin:Admin_only",
                                    failureReason = "Action $eemsAction is not valid on MFE_Admin (only View and Admin apply)"
                                ) { false }
                            }
                        }
                        return@capability
                    }

                    // Business module rules
                    if (actionSlug == "admin") {
                        whenEntitlement(
                            requirement = "eems:rule:admin_bound_to_MFE_Admin_only",
                            failureReason = "Action Admin binds strictly to Module MFE_Admin and never inherits onto ${module.eemsModule}"
                        ) { false }
                        return@capability
                    }

                    whenEntitlement(
                        requirement = "eems:sod03:not_MFE_ADMIN_GIDA",
                        failureReason = "MFE_ADMIN_GIDA has zero access to business-processing modules (SOD-03)"
                    ) { !it.isGidaAdmin() }

                    whenEntitlement(
                        requirement = "eems:module:${module.eemsModule}",
                        failureReason = "Missing EEMS module ${module.eemsModule}"
                    ) { it.hasModule(module.eemsModule) }

                    whenRequest(
                        requirement = "action:${module.eemsModule}:$eemsAction",
                        failureReason = "Action $eemsAction on ${module.eemsModule} is not granted (Internal requires EEMS action or GIDA fine-grained entitlement; External requires EEMS baseline View or MFE elevation within Group ceiling)"
                    ) { req ->
                        val eems = req.eems()
                        when {
                            eems.isInternal() -> {
                                eems.hasAction(module.eemsModule, eemsAction) ||
                                    (!eems.isAdminOrSupportIsolated() &&
                                        req.mfe().hasElevatedAction(module.eemsModule, eemsAction))
                            }
                            eems.isExternal() -> {
                                if (actionSlug == "view") {
                                    eems.hasAction(module.eemsModule, "View")
                                } else {
                                    eems.isWithinMfeCeiling(eemsAction) &&
                                        req.mfe().hasElevatedAction(module.eemsModule, eemsAction)
                                }
                            }
                            else -> false
                        }
                    }
                }
            }
        }
    }

    private fun EemsPayload.isGidaAdmin(): Boolean =
        role().equals("MFE_ADMIN_GIDA", ignoreCase = true)

    private fun EemsPayload.isAdminOrSupportIsolated(): Boolean =
        role()?.uppercase() in ADMIN_MENU_ROLES

    private fun EemsPayload.isWithinMfeCeiling(eemsAction: String): Boolean {
        val allowedCeiling = groups()
            .flatMap { GROUP_MFE_CEILINGS[it].orEmpty() }
            .toSet()
        return allowedCeiling.any { it.equals(eemsAction, ignoreCase = true) }
    }
}
