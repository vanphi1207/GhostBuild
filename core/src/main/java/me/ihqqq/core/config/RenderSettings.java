package me.ihqqq.core.config;

import java.util.function.Consumer;
import java.util.function.Function;

public record RenderSettings(int radius, int updateInterval, int maxPerPlayer, int maxGlobal, int maxSpawnsPerTick,
                             int timeBudgetMs, int maxActivePlacements, int idleTimeoutMinutes,
                             boolean throttle, int slowMspt, int pauseMspt, int resumeMspt) {

    public RenderSettings perBlock(int entities) {
        return new RenderSettings(radius, updateInterval, Math.max(1, maxPerPlayer / entities),
                Math.max(1, maxGlobal / entities), Math.max(1, maxSpawnsPerTick / entities), timeBudgetMs,
                maxActivePlacements, idleTimeoutMinutes, throttle, slowMspt, pauseMspt, resumeMspt);
    }

    public static RenderSettings read(Function<String, Object> source, Consumer<String> warn) {
        String render = "performance.render.";
        String throttlePath = "performance.throttle.";
        int slow = positive(source, warn, throttlePath + "slow-mspt", 40);
        int pause = positive(source, warn, throttlePath + "pause-mspt", 47);
        int resume = positive(source, warn, throttlePath + "resume-mspt", 35);
        if (resume > slow || slow > pause) {
            warn.accept("Cần resume-mspt <= slow-mspt <= pause-mspt, dùng mặc định 35/40/47");
            slow = 40;
            pause = 47;
            resume = 35;
        }
        return new RenderSettings(
                positive(source, warn, render + "radius", 24),
                positive(source, warn, render + "update-interval-ticks", 10),
                positive(source, warn, render + "max-displays-per-player", 1500),
                positive(source, warn, render + "max-displays-global", 20_000),
                positive(source, warn, render + "max-spawns-per-tick", 200),
                positive(source, warn, render + "time-budget-ms", 2),
                positive(source, warn, "performance.placements.max-active-global", 30),
                positive(source, warn, "performance.placements.idle-timeout-minutes", 10),
                !Boolean.FALSE.equals(source.apply(throttlePath + "enabled")),
                slow, pause, resume);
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
