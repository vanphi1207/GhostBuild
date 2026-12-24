package me.ihqqq.core.service;

import me.ihqqq.core.model.BlockState;
import me.ihqqq.core.model.Blueprint;
import me.ihqqq.core.model.Vec3i;
import me.ihqqq.core.service.ProgressTracker.Status;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ProgressTest {

    @Test
    void scansInPiecesAndTracksChanges() {
        BlockState stone = BlockState.parse("minecraft:stone");
        BlockState dirt = BlockState.parse("minecraft:dirt");
        Blueprint blueprint = Blueprint.builder(new Vec3i(3, 2, 2)).set(0, 0, 0, stone).set(2, 1, 1, dirt).build();
        ProgressTracker tracker = new ProgressTracker(blueprint, new Vec3i(10, 0, 10));
        Vec3i first = new Vec3i(10, 0, 10);
        Vec3i second = new Vec3i(12, 1, 11);
        Map<Vec3i, Status> world = new HashMap<>(Map.of(first, Status.CORRECT, second, Status.UNKNOWN));
        ProgressTracker.Checker checker = (p, target) -> {
            assertEquals(p.equals(first) ? stone : dirt, target);
            return world.get(p);
        };
        Set<Vec3i> changed = new HashSet<>();
        tracker.scan(checker, 1, () -> true, changed::add);
        assertFalse(tracker.passed());
        tracker.scan(checker, 100, () -> true, changed::add);
        assertTrue(tracker.passed());
        assertEquals(1, tracker.count(Status.CORRECT));
        assertEquals(1, tracker.count(Status.UNKNOWN));
        assertTrue(changed.isEmpty());

        world.put(second, Status.WRONG);
        assertFalse(tracker.recheck(second, checker)); // lần đầu biết trạng thái
        assertEquals(List.of(new ProgressTracker.Cell(second, dirt)), tracker.nearest(Status.WRONG, first, 5));
        world.put(second, Status.CORRECT);
        assertTrue(tracker.recheck(second, checker));
        assertTrue(tracker.complete());
        assertFalse(tracker.recheck(new Vec3i(0, 0, 0), checker));
    }

    @Test
    void countsItemsPerCell() {
        assertEquals(2, MaterialUnits.of(BlockState.parse("minecraft:oak_slab[type=double]")));
        assertEquals(0, MaterialUnits.of(BlockState.parse("minecraft:oak_door[half=upper]")));
        assertEquals(1, MaterialUnits.of(BlockState.parse("minecraft:oak_stairs[half=bottom]")));
        assertEquals(3, MaterialUnits.of(BlockState.parse("minecraft:candle[candles=3]")));
        assertEquals(2, MaterialUnits.of(BlockState.parse("minecraft:vine[north=true,up=true,west=false]")));
        assertEquals(0, MaterialUnits.of(BlockState.parse("minecraft:water[level=3]")));
    }
}
