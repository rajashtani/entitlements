package com.ias.entitlement.api.security;

import jakarta.servlet.Filter;

/**
 * Marker interface for servlet authentication filters plugged into {@link SecurityConfig}
 * before {@code UsernamePasswordAuthenticationFilter}.
 */
public interface IasAuthenticationFilter extends Filter {
}
