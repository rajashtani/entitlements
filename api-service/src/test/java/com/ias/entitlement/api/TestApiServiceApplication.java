package com.ias.entitlement.api;

import org.springframework.boot.SpringApplication;

/**
 * Local development entry point launched via {@code ./gradlew :api-service:bootTestRun}
 * or directly from an IDE. Boots {@link ApiServiceApplication} with the test classpath
 * (H2, mock EEMS/static-data/directory fixtures, header auth filter, and dev personas endpoint).
 */
public class TestApiServiceApplication {

    public static void main(String[] args) {
        SpringApplication.from(ApiServiceApplication::main)
                .withAdditionalProfiles("local")
                .run(args);
    }
}
