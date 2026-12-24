package me.ihqqq.core.config;

import java.util.function.Consumer;
import java.util.function.Function;

public record ProgressSettings(boolean bossbar, int blocksPerTick, int timeBudgetMs) {

    public static ProgressSettings read(Function<String, Object> source, Consumer<String> warn) {
        return new ProgressSettings(!Boolean.FALSE.equals(source.apply("progress.bossbar")),
                positive(source, warn, "performance.progress.blocks-per-tick", 1000),
                positive(source, warn, "performance.progress.time-budget-ms", 1));
    }

    private static int positive(Function<String, Object> source, Consumer<String> warn, String path, int fallback) {
        if (source.apply(path) instanceof Integer number && number > 0) {
            return number;
        }
        warn.accept(path + " không hợp lệ, dùng mặc định " + fallback);
        return fallback;
    }
}
