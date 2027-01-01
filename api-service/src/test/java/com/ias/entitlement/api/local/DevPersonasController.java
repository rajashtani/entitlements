package com.ias.entitlement.api.local;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@ConditionalOnProperty(name = "ias.local-mocks.enabled", havingValue = "true")
@RequestMapping("/api/v1/dev")
public class DevPersonasController {

    private final LocalMockEemsPayloadProvider mockProvider;

    public DevPersonasController(LocalMockEemsPayloadProvider mockProvider) {
        this.mockProvider = mockProvider;
    }

    @GetMapping("/personas")
    public List<LocalMockEemsPayloadProvider.PersonaSummary> listPersonas() {
        return mockProvider.listPersonas();
    }
}
