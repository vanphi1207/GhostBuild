package me.ihqqq.core.service;

import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CooldownTest {

    @Test
    void blocksRepeatsPerPlayerWithoutExtendingTheWait() {
        AtomicLong now = new AtomicLong(-5);
        Cooldown cooldown = new Cooldown(1, now::get);
        UUID a = new UUID(0, 1);
        UUID b = new UUID(0, 2);
        assertTrue(cooldown.tryUse(a));
        now.addAndGet(999_999);
        assertFalse(cooldown.tryUse(a));
        assertTrue(cooldown.tryUse(b));
        now.addAndGet(1);
        assertTrue(cooldown.tryUse(a));
    }
}
