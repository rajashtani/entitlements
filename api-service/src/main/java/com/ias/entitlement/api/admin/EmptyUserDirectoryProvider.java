package com.ias.entitlement.api.admin;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Default empty {@link UserDirectoryProvider} when no corporate directory adapter is configured.
 * {@link UserFirmDirectoryService} falls back to {@code EemsPayloadProvider} for individual user lookups.
 */
@Component
@ConditionalOnProperty(name = "ias.local-mocks.enabled", havingValue = "false", matchIfMissing = true)
public class EmptyUserDirectoryProvider implements UserDirectoryProvider {

    @Override
    public Collection<AdminDtos.UserDirectoryRecord> findAll() {
        return List.of();
    }

    @Override
    public Optional<AdminDtos.UserDirectoryRecord> findByLoginId(String loginId) {
        return Optional.empty();
    }
}
