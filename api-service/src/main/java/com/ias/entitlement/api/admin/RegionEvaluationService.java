package com.ias.entitlement.api.admin;

import com.ias.entitlement.api.entity.FirmSettingsEntity;
import com.ias.entitlement.api.repository.FirmSettingsRepository;
import com.ias.entitlement.api.security.IasUserPrincipal;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Service-layer Region Evaluation and Flag-Driven Visibility Policy resolver.
 * <ul>
 *   <li>Derives canonical region ({@code NAM}, {@code LATAM}, {@code EMEA}, {@code APAC})
 *       from a firm's legal entity (where onboarding/training occurs, even when a firm
 *       shares a single parent location).</li>
 *   <li>Evaluates separate Internal and External visibility feature flags per region.</li>
 * </ul>
 */
@Service
public class RegionEvaluationService {

    public static final Set<String> CANONICAL_REGIONS = Set.of("NAM", "LATAM", "EMEA", "APAC");

    private static final Set<String> NAM_COUNTRIES = Set.of("US", "USA", "CA", "CAN", "NAM");
    private static final Set<String> LATAM_COUNTRIES = Set.of("BR", "MX", "CL", "CO", "AR", "PE", "UY", "LATAM");
    private static final Set<String> APAC_COUNTRIES = Set.of("SG", "HK", "JP", "AU", "NZ", "CN", "IN", "KR", "TW", "MY", "TH", "APAC");
    private static final Set<String> EMEA_COUNTRIES = Set.of("GB", "UK", "DE", "FR", "NO", "LU", "IE", "NL", "CH", "ES", "IT", "SE", "DK", "FI", "BE", "AT", "AE", "ZA", "EMEA");

    private final FirmSettingsRepository firmSettingsRepository;
    private final DataGroupFeatureFlagProperties featureFlags;

    public RegionEvaluationService(
            FirmSettingsRepository firmSettingsRepository,
            DataGroupFeatureFlagProperties featureFlags
    ) {
        this.firmSettingsRepository = firmSettingsRepository;
        this.featureFlags = featureFlags;
    }

    /**
     * Derives canonical region from a legal entity code (e.g. {@code LE_US_NEWYORK -> NAM},
     * {@code LE_GB_LONDON -> EMEA}, {@code LE_SG_SINGAPORE -> APAC}, {@code LE_BR_SAOPAULO -> LATAM}),
     * falling back to {@code fallbackRegion} if the legal entity is absent or unmapped.
     */
    public String deriveRegionFromLegalEntity(String legalEntityCode, String fallbackRegion) {
        if (legalEntityCode != null && !legalEntityCode.isBlank()) {
            String normalizedLe = legalEntityCode.trim().toUpperCase(Locale.ROOT);
            String override = featureFlags.getLegalEntityRegionOverrides().get(normalizedLe);
            if (override != null && CANONICAL_REGIONS.contains(override)) {
                return override;
            }
            String[] tokens = normalizedLe.split("[_\\-\\s]+");
            for (String token : tokens) {
                if (NAM_COUNTRIES.contains(token)) return "NAM";
                if (LATAM_COUNTRIES.contains(token)) return "LATAM";
                if (APAC_COUNTRIES.contains(token)) return "APAC";
                if (EMEA_COUNTRIES.contains(token)) return "EMEA";
            }
        }
        return normalizeRegion(fallbackRegion);
    }

    public AdminDtos.FirmSummaryDto toFirmSummaryDto(FirmSettingsEntity firm) {
        String derivedRegion = deriveRegionFromLegalEntity(firm.getLegalEntityCode(), firm.getRegion());
        return new AdminDtos.FirmSummaryDto(
                firm.getFirmId(),
                firm.getFirmName(),
                firm.getFirmName(),
                derivedRegion,
                firm.getLegalEntityCode(),
                firm.getEemsGroup(),
                firm.isMakerCheckerEnabled(),
                firm.isActive(),
                firm.getUpdatedBy(),
                firm.getUpdatedAt()
        );
    }

    public String normalizeRegion(String rawRegion) {
        if (rawRegion == null || rawRegion.isBlank()) {
            return "EMEA";
        }
        String upper = rawRegion.trim().toUpperCase(Locale.ROOT);
        if (CANONICAL_REGIONS.contains(upper)) {
            return upper;
        }
        if ("US".equals(upper) || "USA".equals(upper) || "NA".equals(upper) || "NORTH_AMERICA".equals(upper)) {
            return "NAM";
        }
        if ("EU".equals(upper) || "EUROPE".equals(upper) || "UK".equals(upper)) {
            return "EMEA";
        }
        if ("ASIA".equals(upper) || "AP".equals(upper)) {
            return "APAC";
        }
        if ("LA".equals(upper) || "LATIN_AMERICA".equals(upper)) {
            return "LATAM";
        }
        return "EMEA";
    }

    public FirmRegionResolution evaluateFirmRegion(String firmId) {
        if (firmId == null || firmId.isBlank()) {
            return new FirmRegionResolution("EMEA", null, "DEFAULT");
        }
        Optional<FirmSettingsEntity> firmOpt = firmSettingsRepository.findByFirmIdIgnoreCase(firmId.trim());
        if (firmOpt.isEmpty()) {
            return new FirmRegionResolution("EMEA", null, "DEFAULT");
        }
        FirmSettingsEntity firm = firmOpt.get();
        String derived = deriveRegionFromLegalEntity(firm.getLegalEntityCode(), firm.getRegion());
        String source = (firm.getLegalEntityCode() != null && !firm.getLegalEntityCode().isBlank())
                ? "FIRM_LEGAL_ENTITY"
                : "FIRM_REGION_FALLBACK";
        return new FirmRegionResolution(derived, firm.getLegalEntityCode(), source);
    }

    public AdminDtos.DataGroupVisibilityPolicyDto evaluatePolicyForFirm(String firmId) {
        FirmRegionResolution res = evaluateFirmRegion(firmId);
        return buildPolicyDto(res.region(), "External", res.legalEntityCode(), res.source());
    }

    public AdminDtos.DataGroupVisibilityPolicyDto evaluatePolicyForUser(AdminDtos.UserDirectoryRecord user) {
        boolean isExternal = "External".equalsIgnoreCase(user.userType());
        if (isExternal && user.externalFirm() != null && !user.externalFirm().isBlank()) {
            FirmRegionResolution res = evaluateFirmRegion(user.externalFirm());
            return buildPolicyDto(res.region(), "External", res.legalEntityCode(), res.source());
        }
        String region = normalizeRegion(user.region());
        return buildPolicyDto(region, isExternal ? "External" : "Internal", null, "USER_REGION");
    }

    public AdminDtos.DataGroupVisibilityPolicyDto evaluatePolicyForCaller(IasUserPrincipal caller) {
        boolean isExternal = "External".equalsIgnoreCase(caller.userType())
                || "MFE_ADMIN_EXT".equalsIgnoreCase(caller.role());
        if (isExternal && caller.externalFirm() != null && !caller.externalFirm().isBlank()) {
            FirmRegionResolution res = evaluateFirmRegion(caller.externalFirm());
            return buildPolicyDto(res.region(), "External", res.legalEntityCode(), res.source());
        }
        String region = normalizeRegion(caller.region());
        return buildPolicyDto(region, isExternal ? "External" : "Internal", null, "CALLER_REGION");
    }

    public AdminDtos.DataGroupVisibilityPolicyDto evaluatePolicy(String region, String userType) {
        boolean isExternal = "External".equalsIgnoreCase(userType);
        return buildPolicyDto(
                normalizeRegion(region),
                isExternal ? "External" : "Internal",
                null,
                "EXPLICIT_OVERRIDE"
        );
    }

    public boolean isScopeCompatibleWithPolicy(
            DataGroupScope scope,
            AdminDtos.DataGroupVisibilityPolicyDto policy
    ) {
        if (scope == null || policy == null) {
            return true;
        }
        for (String allowedType : scope.allowedStaticDataTypes()) {
            if (policy.visibleStaticDataTypes().contains(allowedType)) {
                return true;
            }
        }
        return false;
    }

    public boolean isStaticDataTypeVisible(
            String staticDataType,
            AdminDtos.DataGroupVisibilityPolicyDto policy
    ) {
        if (staticDataType == null || policy == null) {
            return false;
        }
        return policy.visibleStaticDataTypes().contains(staticDataType.trim().toUpperCase(Locale.ROOT));
    }

    public List<DataGroupScope> allowedCreationScopes() {
        return featureFlags.resolvedAllowedCreationScopes();
    }

    private AdminDtos.DataGroupVisibilityPolicyDto buildPolicyDto(
            String region,
            String userType,
            String legalEntityCode,
            String regionSource
    ) {
        boolean isExternal = "External".equalsIgnoreCase(userType);
        DataGroupFeatureFlagProperties.VisibilityFlags flags = featureFlags.flagsFor(region, isExternal);

        List<String> visibleTypes = new ArrayList<>();
        if (flags.isProductEnabled()) {
            visibleTypes.add("PRODUCT");
        }
        if (flags.isAgencyDealerEnabled()) {
            visibleTypes.add("ISSUING_AGENCY");
            visibleTypes.add("DEALER");
        }

        List<DataGroupScope> allowedScopes = featureFlags.resolvedAllowedCreationScopes();
        DataGroupScope defaultScope = computeDefaultScope(flags, allowedScopes);

        Map<String, AdminDtos.RegionalFlagMatrixEntryDto> regionMatrix = new LinkedHashMap<>();
        for (String canonical : List.of("NAM", "LATAM", "EMEA", "APAC")) {
            DataGroupFeatureFlagProperties.VisibilityFlags intFlags = featureFlags.flagsFor(canonical, false);
            DataGroupFeatureFlagProperties.VisibilityFlags extFlags = featureFlags.flagsFor(canonical, true);
            regionMatrix.put(canonical, new AdminDtos.RegionalFlagMatrixEntryDto(
                    new AdminDtos.VisibilityFlagSetDto(intFlags.isProductEnabled(), intFlags.isAgencyDealerEnabled()),
                    new AdminDtos.VisibilityFlagSetDto(extFlags.isProductEnabled(), extFlags.isAgencyDealerEnabled())
            ));
        }

        return new AdminDtos.DataGroupVisibilityPolicyDto(
                region,
                userType,
                legalEntityCode,
                regionSource,
                flags.isProductEnabled(),
                flags.isAgencyDealerEnabled(),
                List.copyOf(visibleTypes),
                featureFlags.isScopeToggleEnabled(),
                allowedScopes.stream().map(Enum::name).toList(),
                defaultScope.name(),
                regionMatrix
        );
    }

    private static DataGroupScope computeDefaultScope(
            DataGroupFeatureFlagProperties.VisibilityFlags flags,
            List<DataGroupScope> allowedScopes
    ) {
        DataGroupScope preferred;
        if (flags.isProductEnabled() && !flags.isAgencyDealerEnabled()) {
            preferred = DataGroupScope.PRODUCT_ONLY;
        } else if (!flags.isProductEnabled() && flags.isAgencyDealerEnabled()) {
            preferred = DataGroupScope.AGENCY_DEALER_ONLY;
        } else {
            preferred = DataGroupScope.ALL;
        }
        if (allowedScopes.contains(preferred)) {
            return preferred;
        }
        return allowedScopes.getFirst();
    }

    public record FirmRegionResolution(
            String region,
            String legalEntityCode,
            String source
    ) {
    }
}
