package com.ias.entitlement.contract;

import java.util.Objects;

/**
 * Immutable user profile metadata provided on each capability evaluation request.
 *
 * @param loginId        Authenticated user identifier (e.g., {@code ops_supervisor}, {@code issuer_emea_elevated}).
 * @param location       User location or region hint (e.g., {@code EMEA}, {@code NAM}).
 * @param applicationId  Target application identifier (e.g., {@code IAS}, {@code DEP}).
 * @param onBehalfOfFirm Optional client firm identifier when {@code OPERATIONS} acts on behalf of an external firm.
 */
public record UserProfile(
        String loginId,
        String location,
        String applicationId,
        String onBehalfOfFirm
) {
    public UserProfile {
        Objects.requireNonNull(loginId, "loginId must not be null");
        location = location == null ? "" : location;
        applicationId = applicationId == null ? "IAS" : applicationId;
        onBehalfOfFirm = (onBehalfOfFirm != null && onBehalfOfFirm.isBlank()) ? null : onBehalfOfFirm;
    }
}
