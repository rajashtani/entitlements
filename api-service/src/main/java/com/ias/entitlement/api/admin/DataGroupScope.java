package com.ias.entitlement.api.admin;

import java.util.List;
import java.util.Locale;

/**
 * Scope of static data entities permitted inside a Data Group.
 * Editable while a Data Group is In Progress (v1 {@code PENDING_APPROVAL});
 * immutable once Confirmed by Checker ({@code ACTIVE} or any {@code vN+1} draft).
 */
public enum DataGroupScope {
    PRODUCT_ONLY(List.of("PRODUCT")),
    AGENCY_DEALER_ONLY(List.of("ISSUING_AGENCY", "DEALER")),
    ALL(List.of("PRODUCT", "ISSUING_AGENCY", "DEALER"));

    private final List<String> allowedStaticDataTypes;

    DataGroupScope(List<String> allowedStaticDataTypes) {
        this.allowedStaticDataTypes = allowedStaticDataTypes;
    }

    public List<String> allowedStaticDataTypes() {
        return allowedStaticDataTypes;
    }

    public boolean allowsStaticDataType(String staticDataType) {
        if (staticDataType == null || staticDataType.isBlank()) {
            return false;
        }
        String normalized = staticDataType.trim().toUpperCase(Locale.ROOT);
        return allowedStaticDataTypes.contains(normalized);
    }

    public static DataGroupScope fromString(String raw) {
        if (raw == null || raw.isBlank()) {
            throw AdminProblemException.badRequest(
                    "missing-data-group-scope",
                    "Data Group scope is required (PRODUCT_ONLY, AGENCY_DEALER_ONLY, or ALL)"
            );
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        try {
            return DataGroupScope.valueOf(normalized);
        } catch (IllegalArgumentException ex) {
            throw AdminProblemException.badRequest(
                    "invalid-data-group-scope",
                    "Unsupported Data Group scope '" + raw + "'. Allowed values: PRODUCT_ONLY, AGENCY_DEALER_ONLY, ALL"
            );
        }
    }

    public static DataGroupScope inferFromItems(List<AdminDtos.DataGroupItemInput> items) {
        if (items == null || items.isEmpty()) {
            return ALL;
        }
        boolean hasProduct = false;
        boolean hasAgencyOrDealer = false;
        for (AdminDtos.DataGroupItemInput item : items) {
            if (item == null || item.staticDataType() == null) {
                continue;
            }
            String type = item.staticDataType().trim().toUpperCase(Locale.ROOT);
            if ("PRODUCT".equals(type)) {
                hasProduct = true;
            } else if ("ISSUING_AGENCY".equals(type) || "DEALER".equals(type)) {
                hasAgencyOrDealer = true;
            }
        }
        if (hasProduct && !hasAgencyOrDealer) {
            return PRODUCT_ONLY;
        }
        if (!hasProduct && hasAgencyOrDealer) {
            return AGENCY_DEALER_ONLY;
        }
        return ALL;
    }
}
