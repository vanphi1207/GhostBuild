package me.ihqqq.core.config;

import java.util.function.Consumer;
import java.util.function.Function;

public record EasyPlaceSettings(boolean enabled, boolean chests, int chestRadius, int maxChests,
                                boolean allowUnsupported) {

    public static EasyPlaceSettings read(Function<String, Object> source, Consumer<String> warn) {
        return new EasyPlaceSettings(!Boolean.FALSE.equals(source.apply("easyplace.enabled")),
                !Boolean.FALSE.equals(source.apply("easyplace.chests")),
                positive(source, warn, "easyplace.chest-radius", 16),
                positive(source, warn, "easyplace.max-chests", 6),
                !Boolean.FALSE.equals(source.apply("easyplace.allow-unsupported")));
    }

    private static int positive(Function<String, Object> source, Consumer<String> warn, String path, int fallback) {
        if (source.apply(path) instanceof Integer number && number > 0) {
            return number;
        }
        warn.accept(path + " không hợp lệ, dùng mặc định " + fallback);
        return fallback;
    }
}
