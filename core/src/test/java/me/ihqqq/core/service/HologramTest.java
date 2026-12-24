package me.ihqqq.core.service;

import me.ihqqq.core.config.RenderSettings;
import me.ihqqq.core.model.BlockState;
import me.ihqqq.core.model.Blueprint;
import me.ihqqq.core.model.Placement;
import me.ihqqq.core.model.Vec3i;
import me.ihqqq.core.port.HologramRenderer;
import me.ihqqq.core.transform.Mirror;
import me.ihqqq.core.transform.Rotation;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class HologramTest {

    private static final BlockState STONE = BlockState.parse("minecraft:stone");
    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 2);

    private static class Fake implements HologramRenderer<Object> {
        final Set<Vec3i> built = new HashSet<>();
        int alive;

        public boolean needed(UUID viewer, Vec3i p, BlockState s) {
            return !built.contains(p);
        }

        public Object spawn(UUID viewer, Vec3i p, BlockState s) {
            alive++;
            return new Object();
        }

        public boolean alive(Object handle) {
            return true;
        }

        public void remove(Object handle) {
            alive--;
        }
    }

    private static Blueprint cube() {
        var builder = Blueprint.builder(new Vec3i(3, 3, 3));
        for (int x = 0; x < 3; x++) {
            for (int y = 0; y < 3; y++) {
                for (int z = 0; z < 3; z++) {
                    builder.set(x, y, z, STONE);
                }
            }
        }
        return builder.build();
    }

    private static Placement at(int layer) {
        return new Placement("a", A, new Vec3i(10, 0, 0), Mirror.NONE, Rotation.NONE, layer);
    }

    private static RenderSettings settings(int perPlayer, int global, int perTick) {
        return new RenderSettings(24, 10, perPlayer, global, perTick, 1000, 30, 10, true, 40, 47, 35);
    }

    @Test
    void planSkipsHiddenBlocksAndFiltersLayerAndRadius() {
        Vec3i viewer = new Vec3i(9, 0, 0);
        var all = HologramPlanner.plan(cube(), at(-1), viewer, 24, s -> true);
        assertEquals(26, all.size());
        assertEquals(new Vec3i(10, 0, 0), all.keySet().iterator().next());
        assertEquals(9, HologramPlanner.plan(cube(), at(1), viewer, 24, s -> true).size());
        assertEquals(1, HologramPlanner.plan(cube(), at(0), viewer, 1, s -> true).size());
        assertTrue(HologramPlanner.plan(cube(), at(5), viewer, 24, s -> true).isEmpty());
    }

    @Test
    void engineRespectsLimitsAndCleansUp() {
        Fake fake = new Fake();
        var engine = new HologramEngine<>(fake, settings(8, 12, 5), () -> 0L);
        var plan = HologramPlanner.plan(cube(), at(-1), new Vec3i(9, 0, 0), 24, s -> false);
        engine.show(A, plan);
        engine.show(B, plan);
        engine.tick(Throttle.State.PAUSED);
        assertEquals(0, fake.alive);
        engine.tick(Throttle.State.NORMAL);
        assertEquals(5, fake.alive);
        engine.tick(Throttle.State.NORMAL);
        engine.tick(Throttle.State.NORMAL);
        assertEquals(12, fake.alive);
        engine.hide(A);
        engine.clear();
        assertEquals(0, fake.alive);
        assertEquals(0, engine.displayCount());
    }

    @Test
    void builtBlocksDoNotUseSlotsAndReturnWhenBroken() {
        Fake fake = new Fake();
        var engine = new HologramEngine<>(fake, settings(4, 100, 100), () -> 0L);
        var plan = HologramPlanner.plan(cube(), at(0), new Vec3i(9, 0, 0), 24, s -> false);
        Vec3i nearest = plan.keySet().iterator().next();
        fake.built.add(nearest);
        engine.show(A, plan);
        engine.tick(Throttle.State.NORMAL);
        assertEquals(4, fake.alive);
        fake.built.clear();
        engine.show(A, plan);
        engine.tick(Throttle.State.NORMAL);
        assertEquals(4, fake.alive);
        fake.built.add(nearest);
        engine.invalidate(A, nearest);
        engine.tick(Throttle.State.NORMAL);
        assertEquals(3, fake.alive);
        fake.built.clear();
        engine.invalidate(A, nearest);
        engine.tick(Throttle.State.NORMAL);
        assertEquals(4, fake.alive);
    }

    @Test
    void trimRemovesAirAndNearestIgnoresRadius() {
        Blueprint raw = Blueprint.builder(new Vec3i(100, 10, 5)).set(60, 3, 2, STONE).set(61, 4, 2, STONE).build();
        Blueprint trimmed = raw.trimmed();
        assertEquals(new Vec3i(2, 2, 1), trimmed.size());
        assertEquals(STONE, trimmed.get(0, 0, 0));
        assertEquals(new Vec3i(70, 3, 2),
                HologramPlanner.nearest(raw, at(-1), new Vec3i(0, 0, 0)).orElseThrow());
        assertTrue(HologramPlanner.nearest(raw, at(0), new Vec3i(0, 0, 0)).isEmpty());
    }

    @Test
    void matcherChecksOrientationOnly() {
        BlockState stairs = BlockState.parse("a[facing=north,half=bottom,shape=straight,waterlogged=false]");
        assertTrue(BlockMatcher.matches(stairs,
                BlockState.parse("a[facing=north,half=bottom,shape=inner_left,waterlogged=true]")));
        assertFalse(BlockMatcher.matches(stairs, BlockState.parse("a[facing=east,half=bottom]")));
        assertFalse(BlockMatcher.matches(BlockState.parse("a[type=top,waterlogged=false]"),
                BlockState.parse("a[type=bottom,waterlogged=false]")));
        assertTrue(BlockMatcher.matches(BlockState.parse("a[type=left,waterlogged=false]"),
                BlockState.parse("a[type=single,waterlogged=false]")));
    }

    @Test
    void filteringIsSpreadOverTicks() {
        int[] checks = {0};
        Fake fake = new Fake() {
            @Override
            public boolean needed(UUID viewer, Vec3i p, BlockState s) {
                checks[0]++;
                return super.needed(viewer, p, s);
            }
        };
        var engine = new HologramEngine<>(fake, settings(100, 100, 1), () -> 0L);
        var plan = HologramPlanner.plan(cube(), at(-1), new Vec3i(9, 0, 0), 24, s -> false);
        fake.built.addAll(plan.keySet());
        engine.show(A, plan);
        assertEquals(0, checks[0]);
        engine.tick(Throttle.State.NORMAL);
        assertEquals(10, checks[0]);
        engine.tick(Throttle.State.NORMAL);
        engine.tick(Throttle.State.NORMAL);
        engine.tick(Throttle.State.NORMAL);
        assertEquals(27, checks[0]);
        assertEquals(0, fake.alive);
    }

    @Test
    void throttleHasHysteresis() {
        Throttle t = new Throttle();
        assertEquals(Throttle.State.SLOW, t.update(41, true, 40, 47, 35));
        assertEquals(Throttle.State.SLOW, t.update(38, true, 40, 47, 35));
        assertEquals(Throttle.State.PAUSED, t.update(48, true, 40, 47, 35));
        assertEquals(Throttle.State.PAUSED, t.update(38, true, 40, 47, 35));
        assertEquals(Throttle.State.NORMAL, t.update(30, true, 40, 47, 35));
    }
}
