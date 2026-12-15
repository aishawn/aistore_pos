package com.orithos.modules.integration.connector;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Trusted adapter manifests served to the settings page. The runner ships the
 * matching adapter implementation; unknown keys or versions are never started.
 */
@Component
public class ConnectorAdapterCatalog {
    private final ObjectMapper objectMapper;
    private final JsonNode adapters;

    public ConnectorAdapterCatalog(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        try (InputStream input = new ClassPathResource("connector/adapters.json").getInputStream()) {
            JsonNode root = objectMapper.readTree(input);
            if (root == null || !root.isArray()) {
                throw new IllegalStateException("Connector adapter manifest must be a JSON array");
            }
            this.adapters = root;
        } catch (Exception error) {
            throw new IllegalStateException("Connector adapter manifest could not be loaded", error);
        }
    }

    public List<Map<String, Object>> manifest() {
        return objectMapper.convertValue(adapters, new TypeReference<List<Map<String, Object>>>() {});
    }

    public Optional<JsonNode> find(String key) {
        if (key == null) return Optional.empty();
        for (JsonNode adapter : adapters) {
            if (key.equals(adapter.path("key").asText())) return Optional.of(adapter);
        }
        return Optional.empty();
    }

    public List<String> strategyKeys(JsonNode adapter) {
        List<String> keys = new ArrayList<>();
        for (JsonNode item : adapter.path("strategies")) {
            String key = item.path("key").asText("");
            if (!key.isBlank()) keys.add(key);
        }
        return keys;
    }

    public List<String> strategyLabels(JsonNode adapter) {
        List<String> labels = new ArrayList<>();
        for (JsonNode item : adapter.path("strategies")) {
            labels.add(item.path("label").asText(item.path("key").asText()));
        }
        return labels;
    }

    public List<String> datasetKeys(JsonNode adapter) {
        List<String> keys = new ArrayList<>();
        for (JsonNode item : adapter.path("datasets")) {
            String key = item.path("key").asText("");
            if (!key.isBlank()) keys.add(key);
        }
        return keys;
    }

    public List<String> strategyKeysById(String key) {
        return find(key).map(this::strategyKeys).orElse(List.of());
    }
}
