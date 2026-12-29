package com.ias.entitlement.api.eems;

import com.ias.entitlement.contract.EemsPayload;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Production REST adapter for the internal Enterprise Entitlement Management System (EEMS).
 */
@Component
@Profile({"prod", "openshift"})
public class ProdRestEemsPayloadProvider implements EemsPayloadProvider {

    private final RestClient restClient;

    public ProdRestEemsPayloadProvider(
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
