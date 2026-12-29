package com.ias.entitlement.api.admin;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Loads static data fixtures from {@code classpath:static-data-mocks/} in uniform envelope format.
 */
@Component
public class LocalJsonStaticDataProvider implements StaticDataProvider {

    private static final Map<String, String> TYPE_TO_RESOURCE = Map.of(
            "PRODUCT", "static-data-mocks/products.json",
            "DEALER", "static-data-mocks/dealers.json",
            "ISSUING_AGENCY", "static-data-mocks/issuing-agencies.json"
    );

    private final Map<String, List<AdminDtos.StaticDataItemDto>> itemsByType;
    private final Map<String, AdminDtos.StaticDataItemDto> itemsById;

    public LocalJsonStaticDataProvider(ObjectMapper objectMapper) {
        Map<String, List<AdminDtos.StaticDataItemDto>> byType = new LinkedHashMap<>();
        Map<String, AdminDtos.StaticDataItemDto> byId = new LinkedHashMap<>();

        for (Map.Entry<String, String> entry : TYPE_TO_RESOURCE.entrySet()) {
            List<AdminDtos.StaticDataItemDto> loaded = loadFixture(objectMapper, entry.getValue());
            byType.put(entry.getKey(), List.copyOf(loaded));
            for (AdminDtos.StaticDataItemDto item : loaded) {
                byId.put(item.id(), item);
            }
        }

        this.itemsByType = Map.copyOf(byType);
        this.itemsById = Map.copyOf(byId);
    }

    @Override
    public List<AdminDtos.StaticDataItemDto> getItems(String type, String region) {
        String normalizedType = normalizeAndValidateType(type);
        List<AdminDtos.StaticDataItemDto> list = itemsByType.getOrDefault(normalizedType, List.of());
        if (region == null || region.isBlank()) {
            return list.stream().filter(AdminDtos.StaticDataItemDto::active).toList();
        }
        String targetRegion = region.trim();
        return list.stream()
                .filter(AdminDtos.StaticDataItemDto::active)
                .filter(item -> targetRegion.equalsIgnoreCase(item.region()))
                .toList();
    }

    @Override
    public Optional<AdminDtos.StaticDataItemDto> findById(String type, String id) {
        String normalizedType = normalizeAndValidateType(type);
        return itemsByType.getOrDefault(normalizedType, List.of()).stream()
                .filter(item -> item.id().equals(id))
                .findFirst();
    }

    @Override
    public Map<String, AdminDtos.StaticDataItemDto> indexAllById() {
        return itemsById;
    }

    public static String normalizeAndValidateType(String type) {
        if (type == null || type.isBlank()) {
            throw AdminProblemException.badRequest(
                    "invalid-static-data-type",
                    "Static data type is required. Allowed values: PRODUCT, DEALER, ISSUING_AGENCY"
            );
        }
        String upper = type.trim().toUpperCase(Locale.ROOT);
        if (!ALLOWED_TYPES.contains(upper)) {
            throw AdminProblemException.badRequest(
                    "invalid-static-data-type",
                    "Unsupported static data type '" + type + "'. Allowed values: PRODUCT, DEALER, ISSUING_AGENCY",
                    Map.of("allowedTypes", List.of("PRODUCT", "DEALER", "ISSUING_AGENCY"))
            );
        }
        return upper;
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
