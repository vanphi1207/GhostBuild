package me.ihqqq.core.model;

import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

public record BlockState(String id, Map<String, String> properties) {

    public static final BlockState AIR = new BlockState("minecraft:air", Map.of());

    public BlockState {
        properties = Collections.unmodifiableMap(new TreeMap<>(properties));
    }

    public static BlockState parse(String text) {
        int open = text.indexOf('[');
        if (open < 0) {
            return new BlockState(text, Map.of());
        }
        if (!text.endsWith("]")) {
            throw new IllegalArgumentException("Block state thiếu ']': " + text);
        }
        Map<String, String> props = new TreeMap<>();
        for (String pair : text.substring(open + 1, text.length() - 1).split(",")) {
            if (pair.isEmpty()) {
                continue;
            }
            String[] kv = pair.split("=", 2);
            if (kv.length != 2) {
                throw new IllegalArgumentException("Thuộc tính không hợp lệ: " + text);
            }
            props.put(kv[0], kv[1]);
        }
        return new BlockState(text.substring(0, open), props);
    }

    public boolean isAir() {
        return id.equals("minecraft:air") || id.equals("minecraft:cave_air") || id.equals("minecraft:void_air");
    }

    public String asString() {
        if (properties.isEmpty()) {
            return id;
        }
        return id + properties.entrySet().stream()
                .map(e -> e.getKey() + "=" + e.getValue())
                .collect(Collectors.joining(",", "[", "]"));
    }
}
