package com.ias.entitlement.api.local;

import com.ias.entitlement.api.admin.AdminDtos;
import com.ias.entitlement.api.admin.StaticDataProvider;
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
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Local/test {@link StaticDataProvider} backed by JSON fixtures in {@code classpath:static-data-mocks/}.
 */
@Component
@ConditionalOnProperty(name = "ias.local-mocks.enabled", havingValue = "true")
public class LocalJsonStaticDataProvider implements StaticDataProvider {

    private static final Map<String, String> TYPE_TO_RESOURCE = Map.of(
            "PRODUCT", "static-data-mocks/products.json",
            "DEALER", "static-data-mocks/dealers.json",
            "ISSUING_AGENCY", "static-data-mocks/issuing-agencies.json"
    );

    private final Map<String, List<AdminDtos.StaticDataItemDto>> itemsByType;
    private final Map<String, Map<String, AdminDtos.StaticDataItemDto>> itemsByTypeAndId;

    public LocalJsonStaticDataProvider(ObjectMapper objectMapper) {
        Map<String, List<AdminDtos.StaticDataItemDto>> byType = new LinkedHashMap<>();
        Map<String, Map<String, AdminDtos.StaticDataItemDto>> byTypeAndId = new LinkedHashMap<>();

        for (Map.Entry<String, String> entry : TYPE_TO_RESOURCE.entrySet()) {
            List<AdminDtos.StaticDataItemDto> loaded = loadFixture(objectMapper, entry.getValue());
            byType.put(entry.getKey(), List.copyOf(loaded));
            Map<String, AdminDtos.StaticDataItemDto> perTypeIndex = new LinkedHashMap<>();
            for (AdminDtos.StaticDataItemDto item : loaded) {
                perTypeIndex.put(item.id(), item);
            }
            byTypeAndId.put(entry.getKey(), Map.copyOf(perTypeIndex));
        }

        this.itemsByType = Map.copyOf(byType);
        this.itemsByTypeAndId = Map.copyOf(byTypeAndId);
    }

    @Override
    public List<AdminDtos.StaticDataItemDto> getItems(String type, String region, String query) {
        String normalizedType = StaticDataProvider.normalizeAndValidateType(type);
        List<AdminDtos.StaticDataItemDto> list = itemsByType.getOrDefault(normalizedType, List.of());
        String targetRegion = (region == null || region.isBlank()) ? null : region.trim();
        String qLower = (query == null || query.isBlank()) ? null : query.trim().toLowerCase(Locale.ROOT);

        return list.stream()
                .filter(AdminDtos.StaticDataItemDto::active)
                .filter(item -> targetRegion == null || targetRegion.equalsIgnoreCase(item.region()))
                .filter(item -> qLower == null || matchesQuery(item, qLower))
                .toList();
    }

    @Override
    public Optional<AdminDtos.StaticDataItemDto> findById(String type, String id) {
        String normalizedType = StaticDataProvider.normalizeAndValidateType(type);
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(itemsByTypeAndId.getOrDefault(normalizedType, Map.of()).get(id));
    }

    @Override
    public Map<String, AdminDtos.StaticDataItemDto> findByIds(String type, Collection<String> ids) {
        String normalizedType = StaticDataProvider.normalizeAndValidateType(type);
        if (ids == null || ids.isEmpty()) {
            return Map.of();
        }
        Map<String, AdminDtos.StaticDataItemDto> perType = itemsByTypeAndId.getOrDefault(normalizedType, Map.of());
        Map<String, AdminDtos.StaticDataItemDto> resolved = new LinkedHashMap<>();
        for (String id : ids) {
            if (id != null && perType.containsKey(id)) {
                resolved.put(id, perType.get(id));
            }
        }
        return resolved;
    }

    private static boolean matchesQuery(AdminDtos.StaticDataItemDto item, String qLower) {
        return containsIgnoreCase(item.id(), qLower)
                || containsIgnoreCase(item.code(), qLower)
                || containsIgnoreCase(item.name(), qLower);
    }

    private static boolean containsIgnoreCase(String value, String needleLower) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(needleLower);
    }

    private static List<AdminDtos.StaticDataItemDto> loadFixture(ObjectMapper objectMapper, String resourcePath) {
        ClassPathResource resource = new ClassPathResource(resourcePath);
        if (!resource.exists()) {
            return List.of();
        }
        try (InputStream is = resource.getInputStream()) {
            return objectMapper.readValue(is, new TypeReference<>() {});
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to load static data fixture " + resourcePath, ex);
        }
    }
}
