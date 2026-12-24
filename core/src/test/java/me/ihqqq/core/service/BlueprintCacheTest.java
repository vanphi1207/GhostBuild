package me.ihqqq.core.service;

import me.ihqqq.core.model.Blueprint;
import me.ihqqq.core.model.Vec3i;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class BlueprintCacheTest {

    @Test
    void evictsLeastRecentlyUsedAndExpired() {
        AtomicLong now = new AtomicLong();
        BlueprintCache cache = new BlueprintCache(2, Duration.ofNanos(100), now::get);
        Blueprint b = Blueprint.builder(new Vec3i(1, 1, 1)).build();
        cache.put("a", b);
        cache.put("b", b);
        cache.get("a");
        cache.put("c", b);
        assertTrue(cache.get("b").isEmpty());
        assertTrue(cache.get("a").isPresent());
        now.set(100);
        assertTrue(cache.get("a").isEmpty());
    }
}
