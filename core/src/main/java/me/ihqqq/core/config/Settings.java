package me.ihqqq.core.config;

import java.util.function.Consumer;
import java.util.function.Function;

public record Settings(int maxVolume, int maxBlocks, int cacheSize, int cacheExpireMinutes, int maxFileKb) {

    public static Settings read(Function<String, Object> source, Consumer<String> warn) {
        return new Settings(
                positive(source, warn, "performance.schematic.max-volume", 500_000),
                positive(source, warn, "performance.schematic.max-blocks", 100_000),
                positive(source, warn, "performance.schematic.cache-size", 20),
                positive(source, warn, "performance.schematic.cache-expire-minutes", 10),
                positive(source, warn, "performance.schematic.max-file-kb", 4096));
    }

    private static int positive(Function<String, Object> source, Consumer<String> warn, String path, int fallback) {
        Object value = source.apply(path);
        if (value instanceof Integer number && number > 0) {
            return number;
        }
        warn.accept(path + " = " + value + " không hợp lệ, dùng mặc định " + fallback);
        return fallback;
    }
}
