package me.ihqqq.core.service;

import me.ihqqq.core.model.BlockState;
import me.ihqqq.core.model.Vec3i;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PlaceRulesTest {

    private static String placed(String target) {
        return PlaceRules.placeable(BlockState.parse(target)).map(BlockState::asString).orElse(null);
    }

    @Test
    void stripsFreeStates() {
        assertEquals("minecraft:wheat", placed("minecraft:wheat[age=7]"));
        assertEquals("minecraft:end_portal_frame[facing=north]",
                placed("minecraft:end_portal_frame[eye=true,facing=north]"));
        assertEquals("minecraft:tube_coral_fan[waterlogged=false]",
                placed("minecraft:tube_coral_fan[waterlogged=true]"));
        assertEquals("minecraft:oak_leaves[persistent=true,waterlogged=false]",
                placed("minecraft:oak_leaves[distance=1,persistent=false,waterlogged=true]"));
        assertEquals("minecraft:cauldron", placed("minecraft:cauldron"));
        assertNull(placed("minecraft:water_cauldron[level=3]"));
        assertNull(placed("minecraft:water[level=0]"));
        assertNull(placed("minecraft:potted_poppy"));
        assertNull(placed("minecraft:farmland[moisture=7]"));
    }

    @Test
    void findsBothHalves() {
        BlockState upper = BlockState.parse("minecraft:oak_door[half=upper]");
        BlockState head = BlockState.parse("minecraft:red_bed[facing=east,part=head]");
        assertEquals(new Vec3i(0, -1, 0), PlaceRules.toPrimary(upper));
        assertEquals(new Vec3i(-1, 0, 0), PlaceRules.toPrimary(head));
        assertEquals(new Vec3i(0, 1, 0),
                PlaceRules.secondary(BlockState.parse("minecraft:oak_door[half=lower]")).orElseThrow());
        assertEquals(new Vec3i(1, 0, 0),
                PlaceRules.secondary(BlockState.parse("minecraft:red_bed[facing=east,part=foot]")).orElseThrow());
        assertTrue(PlaceRules.secondary(BlockState.parse("minecraft:stone")).isEmpty());
    }
}
