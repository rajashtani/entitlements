package com.ias.entitlement.api.admin;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Pluggable Static Data contract supporting {@code PRODUCT}, {@code DEALER}, and {@code ISSUING_AGENCY}.
 * Designed as an anti-corruption boundary so a future Reference Data Service implementation can fetch
 * heterogeneous Product, Dealer, and Agency object models from separate endpoints and project them
 * into {@link AdminDtos.StaticDataItemDto}.
 */
public interface StaticDataProvider {

    Set<String> ALLOWED_TYPES = Set.of("PRODUCT", "DEALER", "ISSUING_AGENCY");

    List<AdminDtos.StaticDataItemDto> getItems(String type, String region, String query);

    default List<AdminDtos.StaticDataItemDto> getItems(String type, String region) {
        return getItems(type, region, null);
    }

    Optional<AdminDtos.StaticDataItemDto> findById(String type, String id);

    /**
     * Type-scoped batch lookup for resolving display metadata for stored {@code (static_data_type, static_data_id)}
     * pairs without loading the entire catalog or risking ID collisions across entity types.
     */
    Map<String, AdminDtos.StaticDataItemDto> findByIds(String type, Collection<String> ids);

    static String normalizeAndValidateType(String type) {
        if (type == null || type.isBlank()) {
            throw AdminProblemException.badRequest(
                    "invalid-static-data-type",
                    "Static data type is required. Allowed values: PRODUCT, DEALER, ISSUING_AGENCY"
            );
        }
        String upper = type.trim().toUpperCase(Locale.ROOT);
        if (!ALLOWED_TYPES.contains(upper)) {
            throw AdminProblemException.badRequest(
                    "invalid-static-data-type",
                    "Unsupported static data type '" + type + "'. Allowed values: PRODUCT, DEALER, ISSUING_AGENCY",
                    Map.of("allowedTypes", List.of("PRODUCT", "DEALER", "ISSUING_AGENCY"))
            );
        }
        return upper;
    }
}
