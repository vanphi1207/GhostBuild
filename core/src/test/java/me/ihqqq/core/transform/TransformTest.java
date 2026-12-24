package me.ihqqq.core.transform;

import me.ihqqq.core.model.BlockState;
import me.ihqqq.core.model.Blueprint;
import me.ihqqq.core.model.Vec3i;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TransformTest {

    private static final Transform CW = new Transform(Mirror.NONE, Rotation.CW_90);
    private static final Transform FLIP_X = new Transform(Mirror.X, Rotation.NONE);
    private static final Transform FLIP_Z = new Transform(Mirror.Z, Rotation.NONE);

    private static void check(Transform t, String from, String to) {
        assertEquals(BlockState.parse(to), t.state(BlockState.parse(from)), from);
    }

    @Test
    void rotatesPositionsAndSize() {
        Vec3i size = new Vec3i(3, 2, 5);
        assertEquals(new Vec3i(5, 2, 3), CW.size(size));
        assertEquals(new Vec3i(4, 0, 0), CW.position(new Vec3i(0, 0, 0), size));
        assertEquals(new Vec3i(0, 1, 2), CW.position(new Vec3i(2, 1, 4), size));
        assertEquals(new Vec3i(2, 0, 0), FLIP_X.position(new Vec3i(0, 0, 0), size));
        assertEquals(new Vec3i(0, 0, 4), FLIP_Z.position(new Vec3i(0, 0, 0), size));
    }

    @Test
    void directionalStates() {
        check(CW, "a[facing=north]", "a[facing=east]");
        check(CW, "a[facing=up]", "a[facing=up]");
        check(CW, "a[axis=x]", "a[axis=z]");
        check(CW, "a[east=false,north=true]", "a[east=true,south=false]");
        check(CW, "a[rotation=14]", "a[rotation=2]");
        check(FLIP_X, "a[rotation=4]", "a[rotation=12]");
        check(FLIP_Z, "a[rotation=0]", "a[rotation=8]");
        check(CW, "a[orientation=north_up]", "a[orientation=east_up]");
    }

    @Test
    void stairsDoorsChestsAndRails() {
        check(CW, "a[facing=north,shape=inner_left]", "a[facing=east,shape=inner_left]");
        check(FLIP_X, "a[facing=north,shape=inner_left]", "a[facing=north,shape=inner_right]");
        check(FLIP_X, "a[hinge=left]", "a[hinge=right]");
        check(FLIP_Z, "a[type=left]", "a[type=right]");
        check(FLIP_Z, "a[type=top]", "a[type=top]");
        check(CW, "a[shape=north_south]", "a[shape=east_west]");
        check(CW, "a[shape=south_east]", "a[shape=south_west]");
        check(FLIP_X, "a[shape=north_west]", "a[shape=north_east]");
        check(CW, "a[shape=ascending_west]", "a[shape=ascending_north]");
    }

    @Test
    void fourQuarterTurnsAndDoubleMirrorAreIdentity() {
        Blueprint original = Blueprint.builder(new Vec3i(3, 2, 4))
                .set(0, 0, 0, BlockState.parse("minecraft:oak_stairs[facing=west,shape=outer_right]"))
                .set(2, 1, 1, BlockState.parse("minecraft:rail[shape=north_east]"))
                .build();
        for (Transform t : new Transform[]{CW, FLIP_X, FLIP_Z}) {
            Blueprint result = original;
            for (int i = 0; i < 4; i++) {
                result = t.apply(result);
            }
            assertEquals(original.size(), result.size());
            assertEquals(original.get(0, 0, 0), result.get(0, 0, 0));
            assertEquals(original.get(2, 1, 1), result.get(2, 1, 1));
        }
    }
}
