package com.ias.entitlement.api.admin;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Default no-op {@link StaticDataProvider} placeholder until a Reference Data REST client is plugged in.
 * Backs off automatically when {@code ias.local-mocks.enabled=true}.
 */
@Component
@ConditionalOnProperty(name = "ias.local-mocks.enabled", havingValue = "false", matchIfMissing = true)
public class EmptyStaticDataProvider implements StaticDataProvider {

    @Override
    public List<AdminDtos.StaticDataItemDto> getItems(String type, String region, String query) {
        StaticDataProvider.normalizeAndValidateType(type);
        return List.of();
    }

    @Override
    public Optional<AdminDtos.StaticDataItemDto> findById(String type, String id) {
        StaticDataProvider.normalizeAndValidateType(type);
        return Optional.empty();
    }

    @Override
    public Map<String, AdminDtos.StaticDataItemDto> findByIds(String type, Collection<String> ids) {
        StaticDataProvider.normalizeAndValidateType(type);
        return Map.of();
    }
}
