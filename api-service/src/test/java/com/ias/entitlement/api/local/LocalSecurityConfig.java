package com.ias.entitlement.api.local;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Local/test-only security filter chain permitting dev persona discovery and the H2 console.
 */
@Configuration
@ConditionalOnProperty(name = "ias.local-mocks.enabled", havingValue = "true")
public class LocalSecurityConfig {

    @Bean
    @Order(1)
    SecurityFilterChain localDevSecurityFilterChain(HttpSecurity http) throws Exception {
        return http
                .securityMatcher("/api/v1/dev/**", "/h2-console/**")
                .csrf(csrf -> csrf.disable())
                .cors(Customizer.withDefaults())
                .headers(headers -> headers.frameOptions(frame -> frame.sameOrigin()))
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .build();
    }
}
