package com.ias.entitlement.api.admin;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Extensible, flag-based regional visibility and Data Group creation scope configuration.
 * Separates Internal vs. External user visibility per region (NAM, LATAM, EMEA, APAC)
 * rather than hardcoding legacy NIPA / EIPA rules.
 */
@Component
@ConfigurationProperties(prefix = "ias.data-group.feature-flags")
@Getter
public class DataGroupFeatureFlagProperties {

    @Setter
    private boolean scopeToggleEnabled = true;
    private List<String> allowedCreationScopes = new ArrayList<>(List.of("PRODUCT_ONLY", "AGENCY_DEALER_ONLY", "ALL"));
    private Map<String, RegionalVisibilityConfig> regions = defaultRegions();
    private Map<String, String> legalEntityRegionOverrides = new LinkedHashMap<>();

    public void setAllowedCreationScopes(List<String> allowedCreationScopes) {
        this.allowedCreationScopes = allowedCreationScopes == null ? new ArrayList<>() : new ArrayList<>(allowedCreationScopes);
    }

    public void setRegions(Map<String, RegionalVisibilityConfig> regions) {
        if (regions == null || regions.isEmpty()) {
            this.regions = defaultRegions();
            return;
        }
        Map<String, RegionalVisibilityConfig> normalized = new LinkedHashMap<>(defaultRegions());
        regions.forEach((k, v) -> {
            if (k != null && v != null) {
                normalized.put(k.trim().toUpperCase(Locale.ROOT), v);
            }
        });
        this.regions = normalized;
    }

    public void setLegalEntityRegionOverrides(Map<String, String> legalEntityRegionOverrides) {
        Map<String, String> normalized = new LinkedHashMap<>();
        if (legalEntityRegionOverrides != null) {
            legalEntityRegionOverrides.forEach((k, v) -> {
                if (k != null && v != null) {
                    normalized.put(k.trim().toUpperCase(Locale.ROOT), v.trim().toUpperCase(Locale.ROOT));
                }
            });
        }
        this.legalEntityRegionOverrides = normalized;
    }

    public VisibilityFlags flagsFor(String region, boolean externalUser) {
        String key = region == null ? "EMEA" : region.trim().toUpperCase(Locale.ROOT);
        RegionalVisibilityConfig cfg = regions.getOrDefault(key, defaultNonNamConfig());
        VisibilityFlags flags = externalUser ? cfg.getExternal() : cfg.getInternal();
        return flags != null ? flags : new VisibilityFlags(false, true);
    }

    public List<DataGroupScope> resolvedAllowedCreationScopes() {
        if (allowedCreationScopes == null || allowedCreationScopes.isEmpty()) {
            return List.of(DataGroupScope.PRODUCT_ONLY, DataGroupScope.AGENCY_DEALER_ONLY, DataGroupScope.ALL);
        }
        List<DataGroupScope> parsed = allowedCreationScopes.stream()
                .filter(raw -> raw != null && !raw.isBlank())
                .map(DataGroupScope::fromString)
                .distinct()
                .toList();
        return parsed.isEmpty()
                ? List.of(DataGroupScope.PRODUCT_ONLY, DataGroupScope.AGENCY_DEALER_ONLY, DataGroupScope.ALL)
                : parsed;
    }

    private static Map<String, RegionalVisibilityConfig> defaultRegions() {
        Map<String, RegionalVisibilityConfig> map = new LinkedHashMap<>();
        map.put("NAM", new RegionalVisibilityConfig(
                new VisibilityFlags(true, false),
                new VisibilityFlags(true, false)
        ));
        map.put("EMEA", defaultNonNamConfig());
        map.put("APAC", defaultNonNamConfig());
        map.put("LATAM", defaultNonNamConfig());
        return map;
    }

    private static RegionalVisibilityConfig defaultNonNamConfig() {
        return new RegionalVisibilityConfig(
                new VisibilityFlags(false, true),
                new VisibilityFlags(false, true)
        );
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RegionalVisibilityConfig {
        private VisibilityFlags internal = new VisibilityFlags(false, true);
        private VisibilityFlags external = new VisibilityFlags(false, true);
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class VisibilityFlags {
        private boolean productEnabled;
        private boolean agencyDealerEnabled;
    }
}
