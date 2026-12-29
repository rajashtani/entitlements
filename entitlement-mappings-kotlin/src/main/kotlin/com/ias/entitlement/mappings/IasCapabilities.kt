package com.ias.entitlement.mappings

/**
 * Canonical IAS Phase 1 capability keys shared across backend policy evaluation and frontend gating.
 */
object IasCapabilities {
    // --- Menus ---
    const val MENU_DASHBOARD = "ui:menu:dashboard"
    const val MENU_ISSUANCE_PROGRAMS = "ui:menu:issuance:programs"
    const val MENU_ISSUANCE_DIRECT = "ui:menu:issuance:direct"
    const val MENU_TRADE_SETTLEMENT = "ui:menu:trade-settlement"
    const val MENU_PAYMENTS = "ui:menu:payments"
    const val MENU_CORPORATE_ACTIONS = "ui:menu:corporate-actions"
    const val MENU_LEDGER = "ui:menu:ledger"
    const val MENU_RECONCILIATION = "ui:menu:reconciliation"
    const val MENU_REPORTS = "ui:menu:reports"
    const val MENU_ADMIN = "ui:menu:admin"

    // --- Features ---
    const val FEATURE_MANUAL_TRADE = "ui:feature:manual-trade"
    const val FEATURE_PLACING_DEALER_PAYMENT_RESTRICTED = "ui:feature:placing-dealer-payment-restricted"

    // --- Action key builder ---
    fun actionKey(moduleSlug: String, actionSlug: String): String =
        "ui:action:$moduleSlug:$actionSlug"
}
