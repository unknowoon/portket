package com.portket.util;

import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;
import com.fasterxml.jackson.core.util.Separators;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** 객체의 키와 집합을 나타내는 배열은 정렬한다. 열거형은 선언 순서가 계약에 포함되므로 보존한다. */
public final class OpenApiNormalizer {

    private OpenApiNormalizer() {}

    public static String normalize(String rawApiDocs) throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        JsonNode root = mapper.readTree(rawApiDocs);

        if (root instanceof ObjectNode obj) {
            obj.remove("servers"); // 멱등 — 호스트별 변동 제거
        }
        sortArraysRecursively(root);

        Object generic = mapper.convertValue(root, Object.class);

        mapper.enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
        DefaultPrettyPrinter pp = new DefaultPrettyPrinter()
            .withSeparators(Separators.createDefaultInstance()
                .withObjectFieldValueSpacing(Separators.Spacing.AFTER)); // ": "
        pp.indentObjectsWith(new DefaultIndenter("  ", "\n")); // 2-space, LF
        pp.indentArraysWith(new DefaultIndenter("  ", "\n"));
        return mapper.writer(pp).writeValueAsString(generic);
    }

    /** required/tags/parameters 배열만 그래프 전역에서 정렬. enum 등 그 외 배열은 원소 순서 보존. */
    private static void sortArraysRecursively(JsonNode node) {
        if (node instanceof ObjectNode obj) {
            List<Map.Entry<String, JsonNode>> entries = new ArrayList<>();
            obj.fields().forEachRemaining(entries::add);
            for (Map.Entry<String, JsonNode> e : entries) {
                JsonNode child = e.getValue();
                if (child instanceof ArrayNode arr) {
                    switch (e.getKey()) {
                        case "required" -> sortStringArray(arr);
                        case "tags" -> {
                            if (isObjectArray(arr)) sortObjectArrayByField(arr, "name");
                            else sortStringArray(arr);
                        }
                        case "parameters" -> sortParameterArray(arr);
                        default -> { /* enum 포함 그 외 배열: 순서 보존 */ }
                    }
                }
                sortArraysRecursively(child);
            }
        } else if (node instanceof ArrayNode arr) {
            arr.forEach(OpenApiNormalizer::sortArraysRecursively);
        }
    }

    private static boolean isObjectArray(ArrayNode arr) {
        return !arr.isEmpty() && arr.get(0).isObject();
    }

    private static void sortStringArray(ArrayNode arr) {
        reorder(arr, Comparator.comparing(JsonNode::asText));
    }

    private static void sortObjectArrayByField(ArrayNode arr, String field) {
        reorder(arr, Comparator.comparing(n -> n.path(field).asText("")));
    }

    private static void sortParameterArray(ArrayNode arr) {
        if (!isObjectArray(arr)) return;
        reorder(arr, Comparator.<JsonNode, String>comparing(n -> n.path("in").asText(""))
            .thenComparing(n -> n.path("name").asText("")));
    }

    /** ArrayNode 는 in-place sort API 가 없어(2.17.x) List 로 빼서 정렬 후 재구성. */
    private static void reorder(ArrayNode arr, Comparator<JsonNode> cmp) {
        List<JsonNode> items = new ArrayList<>();
        arr.forEach(items::add);
        items.sort(cmp);
        arr.removeAll();
        items.forEach(arr::add);
    }
}
