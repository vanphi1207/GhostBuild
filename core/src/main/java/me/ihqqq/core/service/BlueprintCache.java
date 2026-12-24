package me.ihqqq.core.service;

import me.ihqqq.core.model.Blueprint;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.LongSupplier;

public final class BlueprintCache {

    private record Entry(Blueprint blueprint, long lastUsed) {
    }

    private final int maxSize;
    private final long expiryNanos;
    private final LongSupplier clock;
    private final Map<String, Entry> entries = new LinkedHashMap<>(16, 0.75f, true);

    public BlueprintCache(int maxSize, Duration expiry, LongSupplier nanoClock) {
        this.maxSize = maxSize;
        this.expiryNanos = expiry.toNanos();
        this.clock = nanoClock;
    }

    public synchronized Optional<Blueprint> get(String id) {
        evictExpired();
        Entry entry = entries.get(id);
        if (entry == null) {
            return Optional.empty();
        }
        entries.put(id, new Entry(entry.blueprint(), clock.getAsLong()));
        return Optional.of(entry.blueprint());
    }

    public synchronized void put(String id, Blueprint blueprint) {
        evictExpired();
        entries.put(id, new Entry(blueprint, clock.getAsLong()));
        var oldest = entries.keySet().iterator();
        while (entries.size() > maxSize) {
            oldest.next();
            oldest.remove();
        }
    }

    public synchronized void evictExpired() {
        long now = clock.getAsLong();
        entries.values().removeIf(e -> now - e.lastUsed() >= expiryNanos);
    }
}
