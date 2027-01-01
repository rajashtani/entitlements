package com.ias.entitlement.api.eems;

import com.ias.entitlement.contract.EemsPayload;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * REST adapter for the internal Enterprise Entitlement Management System (EEMS).
 * Active by default in all deployed environments; backs off when {@code ias.local-mocks.enabled=true}.
 */
@Component
@ConditionalOnProperty(name = "ias.local-mocks.enabled", havingValue = "false", matchIfMissing = true)
public class RestEemsPayloadProvider implements EemsPayloadProvider {

    private final RestClient restClient;

    public RestEemsPayloadProvider(
            RestClient.Builder restClientBuilder,
            @Value("${eems.client.base-url}") String baseUrl
    ) {
        this.restClient = restClientBuilder.baseUrl(baseUrl).build();
    }

    @Override
    public EemsPayload fetch(String appName, String loginId) {
        EemsPayload response = restClient.get()
                .uri("/entitlements?appName={appName}&loginId={loginId}", appName, loginId)
                .retrieve()
                .body(EemsPayload.class);
        return response == null ? EemsPayload.empty() : response;
    }
}
