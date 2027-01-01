package com.ias.entitlement.api.local;

import com.ias.entitlement.api.admin.AdminDtos;
import com.ias.entitlement.api.admin.UserDirectoryProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Local/test {@link UserDirectoryProvider} backed by {@code classpath:static-data-mocks/users-directory.json}.
 */
@Component
@ConditionalOnProperty(name = "ias.local-mocks.enabled", havingValue = "true")
public class LocalJsonUserDirectoryProvider implements UserDirectoryProvider {

    private final Map<String, AdminDtos.UserDirectoryRecord> directoryByLoginId;

    public LocalJsonUserDirectoryProvider(ObjectMapper objectMapper) {
        this.directoryByLoginId = loadDirectory(objectMapper);
    }

    @Override
    public Collection<AdminDtos.UserDirectoryRecord> findAll() {
        return directoryByLoginId.values();
    }

    @Override
    public Optional<AdminDtos.UserDirectoryRecord> findByLoginId(String loginId) {
        if (loginId == null || loginId.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(directoryByLoginId.get(loginId.trim()));
    }

    private static Map<String, AdminDtos.UserDirectoryRecord> loadDirectory(ObjectMapper objectMapper) {
        ClassPathResource resource = new ClassPathResource("static-data-mocks/users-directory.json");
        if (!resource.exists()) {
            return Map.of();
        }
        try (InputStream is = resource.getInputStream()) {
            List<AdminDtos.UserDirectoryRecord> list = objectMapper.readValue(is, new TypeReference<>() {});
            Map<String, AdminDtos.UserDirectoryRecord> map = new LinkedHashMap<>();
            for (AdminDtos.UserDirectoryRecord rec : list) {
                map.put(rec.loginId(), rec);
            }
            return Map.copyOf(map);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to load users-directory.json", ex);
        }
    }
}
