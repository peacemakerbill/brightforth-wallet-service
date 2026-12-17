package com.brightforth.wallet.utils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

/** Reads the loosely shaped JSON Safaricom sends. */
public final class Json {
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private Json() {}

    /** The JSON object in {@code raw}, or null when it is empty or not an object. */
    public static Map<String, Object> object(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            Object parsed = MAPPER.readValue(raw, Object.class);
            if (!(parsed instanceof Map<?, ?> m)) return null;
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : m.entrySet()) out.put(String.valueOf(e.getKey()), e.getValue());
            return out;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Walks nested objects: {@code at(map, "Result", "ResultCode")}. Null if any step is missing. */
    public static Object at(Map<String, Object> root, String... path) {
        Object cur = root;
        for (String key : path) {
            if (!(cur instanceof Map<?, ?> m)) return null;
            cur = m.get(key);
        }
        return cur;
    }

    public static String text(Map<String, Object> root, String... path) {
        Object v = at(root, path);
        return v == null ? null : String.valueOf(v);
    }

    /** The list at {@code key}, or an empty list. */
    public static List<?> list(Object value) {
        return value instanceof List<?> l ? l : List.of();
    }
}
