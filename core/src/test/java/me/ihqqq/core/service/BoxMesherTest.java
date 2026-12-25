package me.ihqqq.core.service;

import me.ihqqq.core.model.BlockState;
import me.ihqqq.core.model.Blueprint;
import me.ihqqq.core.model.Box;
import me.ihqqq.core.model.Vec3i;
import me.ihqqq.core.transform.Mirror;
import me.ihqqq.core.transform.Rotation;
import me.ihqqq.core.transform.Transform;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class BoxMesherTest {

    private static Blueprint random(long seed) {
        Random random = new Random(seed);
        var builder = Blueprint.builder(new Vec3i(7, 5, 9));
        for (int x = 0; x < 7; x++) {
            for (int y = 0; y < 5; y++) {
                for (int z = 0; z < 9; z++) {
                    if (random.nextInt(3) > 0) {
                        builder.set(x, y, z, BlockState.parse("minecraft:stone"));
                    }
                }
            }
        }
        return builder.build();
    }

    private static Set<Vec3i> cells(List<Box> boxes) {
        Set<Vec3i> result = new HashSet<>();
        for (Box b : boxes) {
            for (int x = b.min().x(); x <= b.max().x(); x++) {
                for (int y = b.min().y(); y <= b.max().y(); y++) {
                    for (int z = b.min().z(); z <= b.max().z(); z++) {
                        assertTrue(result.add(new Vec3i(x, y, z)), "hộp chồng nhau");
                    }
                }
            }
        }
        return result;
    }

    private static Set<Vec3i> occupied(Blueprint blueprint) {
        Set<Vec3i> result = new HashSet<>();
        Vec3i s = blueprint.size();
        for (int x = 0; x < s.x(); x++) {
            for (int y = 0; y < s.y(); y++) {
                for (int z = 0; z < s.z(); z++) {
                    if (!blueprint.get(x, y, z).isAir()) {
                        result.add(new Vec3i(x, y, z));
                    }
                }
            }
        }
        return result;
    }

    @Test
    void coversExactlyTheBlocksAlsoAfterRotation() {
        Blueprint blueprint = random(1);
        List<Box> boxes = BoxMesher.mesh(blueprint, 10_000);
        assertEquals(occupied(blueprint), cells(boxes));
        for (Mirror mirror : Mirror.values()) {
            for (Rotation rotation : Rotation.values()) {
                Transform t = new Transform(mirror, rotation);
                assertEquals(occupied(t.apply(blueprint)),
                        cells(boxes.stream().map(b -> t.box(b, blueprint.size())).toList()));
            }
        }
    }

    @Test
    void coarsensToStayWithinTheLimit() {
        Blueprint blueprint = random(2);
        List<Box> boxes = BoxMesher.mesh(blueprint, 10);
        assertTrue(boxes.size() <= 10);
        assertTrue(cells(boxes).containsAll(occupied(blueprint)));
    }
}
