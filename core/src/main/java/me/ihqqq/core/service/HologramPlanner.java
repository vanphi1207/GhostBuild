package me.ihqqq.core.service;

import me.ihqqq.core.model.BlockState;
import me.ihqqq.core.model.Blueprint;
import me.ihqqq.core.model.Placement;
import me.ihqqq.core.model.Vec3i;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

public final class HologramPlanner {

    private static final int[][] SIDES = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    private record Candidate(Vec3i position, BlockState state, long distance) {
    }

    private HologramPlanner() {
    }

    public static LinkedHashMap<Vec3i, BlockState> plan(Blueprint blueprint, Placement placement, Vec3i viewer,
                                                        int radius, Predicate<BlockState> occluding) {
        Vec3i origin = placement.origin();
        Vec3i size = blueprint.size();
        int layer = placement.layer();
        int minY = Math.max(layer < 0 ? 0 : layer, viewer.y() - radius - origin.y());
        int maxY = Math.min(layer < 0 ? size.y() - 1 : layer, viewer.y() + radius - origin.y());
        List<Candidate> found = new ArrayList<>();
        long limit = (long) radius * radius;
        for (int y = minY; y <= Math.min(maxY, size.y() - 1); y++) {
            for (int z = Math.max(0, viewer.z() - radius - origin.z());
                 z <= Math.min(size.z() - 1, viewer.z() + radius - origin.z()); z++) {
                for (int x = Math.max(0, viewer.x() - radius - origin.x());
                     x <= Math.min(size.x() - 1, viewer.x() + radius - origin.x()); x++) {
                    BlockState state = blueprint.get(x, y, z);
                    if (state.isAir()) {
                        continue;
                    }
                    long dx = origin.x() + x - viewer.x();
                    long dy = origin.y() + y - viewer.y();
                    long dz = origin.z() + z - viewer.z();
                    long distance = dx * dx + dy * dy + dz * dz;
                    if (distance > limit || hidden(blueprint, x, y, z, layer, occluding)) {
                        continue;
                    }
                    found.add(new Candidate(new Vec3i(origin.x() + x, origin.y() + y, origin.z() + z), state, distance));
                }
            }
        }
        found.sort(Comparator.comparingLong(Candidate::distance));
        LinkedHashMap<Vec3i, BlockState> result = new LinkedHashMap<>(found.size() * 2);
        found.forEach(c -> result.put(c.position(), c.state()));
        return result;
    }

    public static Optional<Vec3i> nearest(Blueprint blueprint, Placement placement, Vec3i viewer) {
        Vec3i origin = placement.origin();
        Vec3i size = blueprint.size();
        int layer = placement.layer();
        Vec3i best = null;
        long bestDistance = Long.MAX_VALUE;
        for (int y = Math.max(layer, 0); y < (layer < 0 ? size.y() : Math.min(layer + 1, size.y())); y++) {
            for (int z = 0; z < size.z(); z++) {
                for (int x = 0; x < size.x(); x++) {
                    if (blueprint.get(x, y, z).isAir()) {
                        continue;
                    }
                    long dx = origin.x() + x - viewer.x();
                    long dy = origin.y() + y - viewer.y();
                    long dz = origin.z() + z - viewer.z();
                    long distance = dx * dx + dy * dy + dz * dz;
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        best = new Vec3i(origin.x() + x, origin.y() + y, origin.z() + z);
                    }
                }
            }
        }
        return Optional.ofNullable(best);
    }

    private static boolean hidden(Blueprint blueprint, int x, int y, int z, int layer,
                                  Predicate<BlockState> occluding) {
        Vec3i size = blueprint.size();
        for (int[] side : SIDES) {
            int nx = x + side[0];
            int ny = y + side[1];
            int nz = z + side[2];
            if (nx < 0 || ny < 0 || nz < 0 || nx >= size.x() || ny >= size.y() || nz >= size.z()
                    || (layer >= 0 && ny != layer) || !occluding.test(blueprint.get(nx, ny, nz))) {
                return false;
            }
        }
        return true;
    }
}
