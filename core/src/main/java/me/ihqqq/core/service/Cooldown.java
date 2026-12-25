package me.ihqqq.core.service;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongSupplier;

/** Thời gian chờ theo người chơi cho các lệnh tốn tài nguyên. Chỉ dùng trên một luồng. */
public final class Cooldown {

    private final long nanos;
    private final LongSupplier clock;
    private final Map<UUID, Long> last = new HashMap<>();

    public Cooldown(long millis, LongSupplier nanoClock) {
        this.nanos = millis * 1_000_000L;
        this.clock = nanoClock;
    }

    /** true nếu được chạy; lần bị từ chối không kéo dài thời gian chờ. */
    public boolean tryUse(UUID player) {
        long now = clock.getAsLong();
        Long previous = last.get(player);
        if (previous != null && now - previous < nanos) {
            return false;
        }
        // Dọn các mục đã hết hạn để bảng không lớn mãi
        last.values().removeIf(used -> now - used >= nanos);
        last.put(player, now);
        return true;
    }
}
