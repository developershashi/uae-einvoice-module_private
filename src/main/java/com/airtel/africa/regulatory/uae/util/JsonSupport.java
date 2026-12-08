package com.airtel.africa.regulatory.uae.util;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Optional;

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
}
