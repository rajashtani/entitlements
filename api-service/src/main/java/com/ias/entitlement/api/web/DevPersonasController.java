package com.ias.entitlement.api.web;

import com.ias.entitlement.api.eems.LocalMockEemsPayloadProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@Profile({"local", "test"})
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
