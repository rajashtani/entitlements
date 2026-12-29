package com.ias.entitlement.api.security;

import com.ias.entitlement.contract.EntitlementEvaluator;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

/**
 * Spring Security 7.2.0 configuration keeping policy rules outside Spring Security:
 * Spring Security handles authentication, SecurityContext, enforcement delegation, and RFC 9457 error handling.
 */
@Configuration
public class SecurityConfig {

    private static final String[] ADMIN_API_PATHS = {
            "/api/v1/static-data/**",
            "/api/v1/entitlement-definitions/**",
            "/api/v1/users/**",
            "/api/v1/firms/**",
            "/api/v1/data-groups/**",
            "/api/v1/assignments/**",
            "/api/v1/approvals/**"
    };

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            EntitlementEvaluator evaluator,
            ProblemDetailAccessDeniedHandler accessDeniedHandler,
            ObjectProvider<LocalHeaderAuthFilter> localAuthFilterProvider
    ) throws Exception {
        CapabilityAuthorizationManager adminViewAuth =
                new CapabilityAuthorizationManager(evaluator, "ui:action:admin:view");
        CapabilityAuthorizationManager adminWriteAuth =
                new CapabilityAuthorizationManager(evaluator, "ui:action:admin:admin");

        http
                .csrf(csrf -> csrf.disable())
                .cors(Customizer.withDefaults())
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(headers -> headers.frameOptions(frame -> frame.sameOrigin()))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED))
                        .accessDeniedHandler(accessDeniedHandler)
                )
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers("/api/v1/dev/personas").permitAll()
                        .requestMatchers("/h2-console/**").permitAll()
                        .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**").permitAll()
                        .requestMatchers("/api/v1/protected/direct-issuance")
                            .access(new CapabilityAuthorizationManager(evaluator, "ui:menu:issuance:direct"))
                        .requestMatchers("/api/v1/protected/admin-action")
                            .access(adminWriteAuth)
                        .requestMatchers("/api/v1/protected/manual-trade")
                            .access(new CapabilityAuthorizationManager(evaluator, "ui:feature:manual-trade"))
                        .requestMatchers(HttpMethod.GET, ADMIN_API_PATHS).access(adminViewAuth)
                        .requestMatchers(HttpMethod.POST, ADMIN_API_PATHS).access(adminWriteAuth)
                        .requestMatchers(HttpMethod.PUT, ADMIN_API_PATHS).access(adminWriteAuth)
                        .requestMatchers(HttpMethod.DELETE, ADMIN_API_PATHS).access(adminWriteAuth)
                        .requestMatchers("/api/v1/**").authenticated()
                        .anyRequest().permitAll()
                );

        localAuthFilterProvider.ifAvailable(filter ->
                http.addFilterBefore(filter, UsernamePasswordAuthenticationFilter.class));

        return http.build();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOriginPatterns(List.of("http://localhost:*", "http://127.0.0.1:*"));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        config.setExposedHeaders(List.of("Content-Type"));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
