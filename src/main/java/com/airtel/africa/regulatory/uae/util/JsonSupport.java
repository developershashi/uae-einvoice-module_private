package com.airtel.africa.regulatory.uae.util;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Read-only JSON helpers. Uses its own mapper so the module does not depend on how the rest of the
 * application customises Jackson. Bodies are never rewritten: ESB only reads a few fields from them.
 */
public final class JsonSupport {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private JsonSupport() {
    }

    /** Parses a JSON object; empty for blank input, invalid JSON, or a non-object value. */
    public static Optional<JsonNode> parseObject(String json) {
        if (json == null || json.isBlank()) {
            return Optional.empty();
        }
        try {
            JsonNode node = MAPPER.readTree(json);
            return node != null && node.isObject() ? Optional.of(node) : Optional.empty();
        } catch (JsonProcessingException e) {
            return Optional.empty();
        }
    }

    /** True when the text is valid JSON of any kind (object, array or scalar). */
    public static boolean isJson(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        try {
            MAPPER.readTree(text);
            return true;
        } catch (JsonProcessingException e) {
            return false;
        }
    }

    /**
     * True when the dotted path (for example {@code Document.Seller.EndpointID}) exists and holds a value: not
     * missing, not null, not blank text, and not an empty object or array.
     */
    public static boolean hasValue(JsonNode root, String dottedPath) {
        JsonNode node = root;
        for (String segment : dottedPath.split("\\.")) {
            node = node == null ? null : node.get(segment);
            if (node == null || node.isNull()) {
                return false;
            }
        }
        if (node.isTextual()) {
            return !node.asText().isBlank();
        }
        return !node.isContainerNode() || !node.isEmpty();
    }

    /** Text value at a dotted path (for example {@code compliance.status}), or null when absent or not a scalar. */
    public static String textAt(JsonNode root, String dottedPath) {
        JsonNode node = root;
        for (String segment : dottedPath.split("\\.")) {
            node = node == null ? null : node.get(segment);
        }
        return node != null && node.isValueNode() && !node.isNull() ? node.asText() : null;
    }

    /**
     * Value at a dotted path as text: a scalar as its text, an object or array as compact JSON, and null when
     * the path is absent or holds null.
     */
    public static String valueAt(JsonNode root, String dottedPath) {
        JsonNode node = root;
        for (String segment : dottedPath.split("\\.")) {
            node = node == null ? null : node.get(segment);
        }
        if (node == null || node.isNull()) {
            return null;
        }
        return node.isValueNode() ? node.asText() : node.toString();
    }

    /** Text value of a field, or null when absent, null or not a scalar. */
    public static String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value != null && value.isValueNode() && !value.isNull() ? value.asText() : null;
    }

    /** First element of {@code document[]}, or the object itself when it already is a document. */
    public static Optional<JsonNode> firstDocument(String body) {
        Optional<JsonNode> root = parseObject(body);
        if (root.isEmpty()) {
            return Optional.empty();
        }
        JsonNode documents = root.get().get("document");
        if (documents != null && documents.isArray()) {
            return documents.isEmpty() ? Optional.empty() : Optional.of(documents.get(0));
        }
        return root.get().has("documentUUID") ? root : Optional.empty();
    }

    /**
     * Upper-cased text of every scalar field called {@code fieldName} (case-insensitive) anywhere in the JSON, at
     * any depth, including inside arrays. Used to find JFC's {@code action} wherever it sits in an answer.
     */
    public static Set<String> findFieldValues(String json, String fieldName) {
        if (json == null || json.isBlank()) {
            return Set.of();
        }
        try {
            return findFieldValues(MAPPER.readTree(json), fieldName);
        } catch (JsonProcessingException e) {
            return Set.of();
        }
    }

    public static Set<String> findFieldValues(JsonNode node, String fieldName) {
        Set<String> values = new LinkedHashSet<>();
        collect(node, fieldName, values);
        return values;
    }

    private static void collect(JsonNode node, String fieldName, Set<String> values) {
        if (node == null) {
            return;
        }
        if (node.isObject()) {
            node.fields().forEachRemaining(entry -> {
                JsonNode value = entry.getValue();
                if (entry.getKey().equalsIgnoreCase(fieldName) && value.isValueNode() && !value.isNull()) {
                    values.add(value.asText().trim().toUpperCase(Locale.ROOT));
                } else {
                    collect(value, fieldName, values);
                }
            });
        } else if (node.isArray()) {
            node.forEach(child -> collect(child, fieldName, values));
        }
    }

    /**
     * Overlays the document of a callback on the document stored earlier and returns {@code {"document":[...]}}.
     * Values present in the callback win, null values never wipe a known value, and objects (compliance,
     * eDelivery) are merged field by field, so a delivery callback keeps the compliance block already known.
     */
    public static String mergeDocument(String storedResponse, JsonNode callbackDocument) {
        ObjectNode merged = storedResponse == null ? MAPPER.createObjectNode()
                : firstDocument(storedResponse).filter(JsonNode::isObject)
                        .map(node -> ((ObjectNode) node).deepCopy()).orElseGet(MAPPER::createObjectNode);
        merge(merged, callbackDocument);
        ObjectNode root = MAPPER.createObjectNode();
        root.putArray("document").add(merged);
        return root.toString();
    }

    private static void merge(ObjectNode target, JsonNode source) {
        if (source == null || !source.isObject()) {
            return;
        }
        source.fields().forEachRemaining(entry -> {
            JsonNode value = entry.getValue();
            if (value == null || value.isNull()) {
                return;
            }
            JsonNode existing = target.get(entry.getKey());
            if (value.isObject() && existing != null && existing.isObject()) {
                merge((ObjectNode) existing, value);
            } else {
                target.set(entry.getKey(), value.deepCopy());
            }
        });
    }
}
