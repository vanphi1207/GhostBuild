package me.ihqqq.core.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public record Box(Vec3i min, Vec3i max) {

    public static Box of(Vec3i origin, Vec3i size) {
        return new Box(origin, new Vec3i(origin.x() + size.x() - 1, origin.y() + size.y() - 1,
                origin.z() + size.z() - 1));
    }

    public Optional<Box> overlap(Box other) {
        Vec3i low = new Vec3i(Math.max(min.x(), other.min.x()), Math.max(min.y(), other.min.y()),
                Math.max(min.z(), other.min.z()));
        Vec3i high = new Vec3i(Math.min(max.x(), other.max.x()), Math.min(max.y(), other.max.y()),
                Math.min(max.z(), other.max.z()));
        boolean empty = low.x() > high.x() || low.y() > high.y() || low.z() > high.z();
        return empty ? Optional.empty() : Optional.of(new Box(low, high));
    }

    public List<Vec3i> samples() {
        List<Vec3i> points = new ArrayList<>(9);
        for (int x : new int[]{min.x(), max.x()}) {
            for (int y : new int[]{min.y(), max.y()}) {
                for (int z : new int[]{min.z(), max.z()}) {
                    points.add(new Vec3i(x, y, z));
                }
            }
        }
        points.add(new Vec3i(Math.floorDiv(min.x() + max.x(), 2), Math.floorDiv(min.y() + max.y(), 2),
                Math.floorDiv(min.z() + max.z(), 2)));
        return points;
    }
}
