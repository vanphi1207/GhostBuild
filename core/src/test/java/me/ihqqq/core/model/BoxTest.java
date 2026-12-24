package me.ihqqq.core.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BoxTest {

    @Test
    void overlapAndSamples() {
        Box build = Box.of(new Vec3i(0, 0, 0), new Vec3i(10, 5, 10));
        assertEquals(new Vec3i(9, 4, 9), build.max());
        Box region = new Box(new Vec3i(4, -64, 4), new Vec3i(6, 320, 20));
        assertEquals(new Box(new Vec3i(4, 0, 4), new Vec3i(6, 4, 9)), build.overlap(region).orElseThrow());
        assertTrue(build.overlap(new Box(new Vec3i(10, 0, 0), new Vec3i(12, 1, 1))).isEmpty());
        assertEquals(9, build.samples().size());
        assertTrue(build.samples().contains(new Vec3i(4, 2, 4)));
    }
}
