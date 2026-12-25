package me.ihqqq.core.service;

import me.ihqqq.core.model.Vec3i;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AimingTest {

    @Test
    void zoomSlowsDownNearTheTarget() {
        assertEquals(6, Aiming.zoomStep(60, true));
        assertEquals(3, Aiming.zoomStep(10, true));
        assertEquals(1, Aiming.zoomStep(4, true));
        assertEquals(0, Aiming.zoomStep(2, true));
        assertEquals(-1, Aiming.zoomStep(2, false));
        assertEquals(-6, Aiming.zoomStep(60, false));
    }

    @Test
    void readsFacingFromAnyYaw() {
        assertEquals("south", Aiming.facing(10));
        assertEquals("west", Aiming.facing(90));
        assertEquals("north", Aiming.facing(-180));
        assertEquals("east", Aiming.facing(-90));
        assertEquals("south", Aiming.facing(725));
    }

    @Test
    void vantageGrowsWithTheBuildButStaysBounded() {
        assertEquals(new Aiming.Vantage(8, 7), Aiming.vantage(new Vec3i(3, 3, 3)));
        assertEquals(new Aiming.Vantage(19, 21.5), Aiming.vantage(new Vec3i(20, 12, 10)));
        assertEquals(new Aiming.Vantage(32, 32), Aiming.vantage(new Vec3i(100, 80, 100)));
    }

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
