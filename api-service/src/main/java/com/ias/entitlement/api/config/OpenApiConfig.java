package com.ias.entitlement.api.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    OpenAPI iasEntitlementOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("IAS Entitlement & Policy Platform API")
                        .version("v1")
                        .description("Entitlement evaluation, 4-eyes policy checks, and admin APIs."));
    }
}
