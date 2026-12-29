package com.ias.entitlement.api.admin;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Pluggable Static Data contract supporting the allowlist {@code PRODUCT}, {@code DEALER}, {@code ISSUING_AGENCY}.
 */
public interface StaticDataProvider {

    Set<String> ALLOWED_TYPES = Set.of("PRODUCT", "DEALER", "ISSUING_AGENCY");

    List<AdminDtos.StaticDataItemDto> getItems(String type, String region);

    Optional<AdminDtos.StaticDataItemDto> findById(String type, String id);

    Map<String, AdminDtos.StaticDataItemDto> indexAllById();
}
