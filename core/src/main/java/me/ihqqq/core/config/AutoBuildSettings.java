package me.ihqqq.core.config;

import java.util.function.Consumer;
import java.util.function.Function;

/**
 * @param intervalTicks số tick giữa hai lần đặt của một người
 * @param blocksPerTick số lần đặt tối đa mỗi tick của cả server
 * @param scanPerTick   số ô được xét tối đa mỗi tick của cả server
 * @param retryTicks    nghỉ bao lâu khi không còn gì đặt được (chờ bỏ thêm đồ)
 */
public record AutoBuildSettings(boolean enabled, int intervalTicks, int blocksPerTick, int scanPerTick,
                                int timeBudgetMs, int retryTicks, boolean particles, boolean sound) {

    public static AutoBuildSettings read(Function<String, Object> source, Consumer<String> warn) {
        return new AutoBuildSettings(!Boolean.FALSE.equals(source.apply("autobuild.enabled")),
                positive(source, warn, "autobuild.interval-ticks", 4),
                positive(source, warn, "autobuild.max-blocks-per-tick", 4),
                positive(source, warn, "autobuild.max-scan-per-tick", 200),
                positive(source, warn, "autobuild.time-budget-ms", 1),
                positive(source, warn, "autobuild.retry-ticks", 40),
                !Boolean.FALSE.equals(source.apply("autobuild.particles")),
                !Boolean.FALSE.equals(source.apply("autobuild.sound")));
    }

    private static int positive(Function<String, Object> source, Consumer<String> warn, String path, int fallback) {
        if (source.apply(path) instanceof Integer number && number > 0) {
            return number;
        }
        warn.accept(path + " không hợp lệ, dùng mặc định " + fallback);
        return fallback;
    }
}
