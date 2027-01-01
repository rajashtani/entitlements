package com.ias.entitlement.api.local;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Adds local/test persona header security schemes to Swagger UI when local mocks are enabled.
 */
@Configuration
@ConditionalOnProperty(name = "ias.local-mocks.enabled", havingValue = "true")
public class LocalOpenApiConfig {

    @Bean
    OpenApiCustomizer localHeaderOpenApiCustomizer() {
        return openApi -> {
            Components components = openApi.getComponents();
            if (components == null) {
                components = new Components();
                openApi.setComponents(components);
            }

            components.addSecuritySchemes(
                    LocalHeaderAuthFilter.HEADER_LOGIN_ID,
                    new SecurityScheme()
                            .type(SecurityScheme.Type.APIKEY)
                            .in(SecurityScheme.In.HEADER)
                            .name(LocalHeaderAuthFilter.HEADER_LOGIN_ID)
                            .description("Local/test persona login ID (see GET /api/v1/dev/personas)")
            );
            components.addSecuritySchemes(
                    LocalHeaderAuthFilter.HEADER_LOCATION,
                    new SecurityScheme()
                            .type(SecurityScheme.Type.APIKEY)
                            .in(SecurityScheme.In.HEADER)
                            .name(LocalHeaderAuthFilter.HEADER_LOCATION)
                            .description("User location header (defaults to EMEA)")
            );
            components.addSecuritySchemes(
                    LocalHeaderAuthFilter.HEADER_APP_NAME,
                    new SecurityScheme()
                            .type(SecurityScheme.Type.APIKEY)
                            .in(SecurityScheme.In.HEADER)
                            .name(LocalHeaderAuthFilter.HEADER_APP_NAME)
                            .description("Application name header (defaults to IAS)")
            );
            components.addSecuritySchemes(
                    LocalHeaderAuthFilter.HEADER_ON_BEHALF_OF_FIRM,
                    new SecurityScheme()
                            .type(SecurityScheme.Type.APIKEY)
                            .in(SecurityScheme.In.HEADER)
                            .name(LocalHeaderAuthFilter.HEADER_ON_BEHALF_OF_FIRM)
                            .description("Optional on-behalf-of firm identifier")
            );

            openApi.addSecurityItem(new SecurityRequirement()
                    .addList(LocalHeaderAuthFilter.HEADER_LOGIN_ID)
                    .addList(LocalHeaderAuthFilter.HEADER_LOCATION)
                    .addList(LocalHeaderAuthFilter.HEADER_APP_NAME)
                    .addList(LocalHeaderAuthFilter.HEADER_ON_BEHALF_OF_FIRM));
        };
    }
}
