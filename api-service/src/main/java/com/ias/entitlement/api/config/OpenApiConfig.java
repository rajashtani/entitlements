package com.ias.entitlement.api.config;

import com.ias.entitlement.api.security.LocalHeaderAuthFilter;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    OpenAPI iasEntitlementOpenApi() {
        SecurityScheme loginIdScheme = new SecurityScheme()
                .type(SecurityScheme.Type.APIKEY)
                .in(SecurityScheme.In.HEADER)
                .name(LocalHeaderAuthFilter.HEADER_LOGIN_ID)
                .description("Local/test persona login ID (see GET /api/v1/dev/personas)");

        SecurityScheme locationScheme = new SecurityScheme()
                .type(SecurityScheme.Type.APIKEY)
                .in(SecurityScheme.In.HEADER)
                .name(LocalHeaderAuthFilter.HEADER_LOCATION)
                .description("User location header (defaults to EMEA)");

        SecurityScheme appNameScheme = new SecurityScheme()
                .type(SecurityScheme.Type.APIKEY)
                .in(SecurityScheme.In.HEADER)
                .name(LocalHeaderAuthFilter.HEADER_APP_NAME)
                .description("Application name header (defaults to IAS)");

        SecurityScheme onBehalfOfFirmScheme = new SecurityScheme()
                .type(SecurityScheme.Type.APIKEY)
                .in(SecurityScheme.In.HEADER)
                .name(LocalHeaderAuthFilter.HEADER_ON_BEHALF_OF_FIRM)
                .description("Optional on-behalf-of firm identifier");

        return new OpenAPI()
                .info(new Info()
                        .title("IAS Entitlement & Policy Platform API")
                        .version("v1")
                        .description("Entitlement evaluation, 4-eyes policy checks, and admin APIs."))
                .components(new Components()
                        .addSecuritySchemes(LocalHeaderAuthFilter.HEADER_LOGIN_ID, loginIdScheme)
                        .addSecuritySchemes(LocalHeaderAuthFilter.HEADER_LOCATION, locationScheme)
                        .addSecuritySchemes(LocalHeaderAuthFilter.HEADER_APP_NAME, appNameScheme)
                        .addSecuritySchemes(LocalHeaderAuthFilter.HEADER_ON_BEHALF_OF_FIRM, onBehalfOfFirmScheme))
                .addSecurityItem(new SecurityRequirement()
                        .addList(LocalHeaderAuthFilter.HEADER_LOGIN_ID)
                        .addList(LocalHeaderAuthFilter.HEADER_LOCATION)
                        .addList(LocalHeaderAuthFilter.HEADER_APP_NAME)
                        .addList(LocalHeaderAuthFilter.HEADER_ON_BEHALF_OF_FIRM));
    }
}
