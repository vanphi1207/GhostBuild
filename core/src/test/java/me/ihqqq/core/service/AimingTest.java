package me.ihqqq.core.service;

import me.ihqqq.core.model.Vec3i;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AimingTest {

    @Test
    void buildExtendsAwayFromThePlayer() {
        Vec3i target = new Vec3i(10, 64, 10);
        Vec3i size = new Vec3i(5, 3, 8);
        assertEquals(new Vec3i(8, 64, 3), Aiming.origin(target, size, "north"));
        assertEquals(new Vec3i(8, 64, 10), Aiming.origin(target, size, "south"));
        assertEquals(new Vec3i(6, 64, 6), Aiming.origin(target, size, "west"));
        assertEquals(new Vec3i(10, 64, 6), Aiming.origin(target, size, "east"));
    }
}
