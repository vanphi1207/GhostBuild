package me.ihqqq.core.service;

import me.ihqqq.core.model.Blueprint;
import me.ihqqq.core.model.Box;
import me.ihqqq.core.model.Vec3i;

import java.util.ArrayList;
import java.util.List;

/**
 * Gộp các block liền nhau thành ít hình hộp nhất có thể (tham lam), để vẽ đúng hình dạng công trình
 * bằng ít entity. Nếu vẫn vượt giới hạn thì làm thô dần (2x2x2, 3x3x3...). Chạy được ngoài luồng chính.
 */
public final class BoxMesher {

    private BoxMesher() {
    }

    public static List<Box> mesh(Blueprint blueprint, int maxBoxes) {
        Vec3i size = blueprint.size();
        for (int step = 1; ; step++) {
            List<Box> boxes = mesh(blueprint, step, maxBoxes);
            if (boxes != null) {
                return boxes;
            }
            if (step >= Math.max(size.x(), Math.max(size.y(), size.z()))) {
                return List.of(Box.of(new Vec3i(0, 0, 0), size));
            }
        }
    }

    /** null nếu cần nhiều hơn {@code limit} hộp. */
    private static List<Box> mesh(Blueprint blueprint, int step, int limit) {
        Vec3i size = blueprint.size();
        int w = (size.x() + step - 1) / step;
        int h = (size.y() + step - 1) / step;
        int l = (size.z() + step - 1) / step;
        boolean[] free = new boolean[w * h * l];
        for (int y = 0; y < size.y(); y++) {
            for (int z = 0; z < size.z(); z++) {
                for (int x = 0; x < size.x(); x++) {
                    if (!blueprint.get(x, y, z).isAir()) {
                        free[x / step + w * (z / step + l * (y / step))] = true;
                    }
                }
            }
        }
        List<Box> boxes = new ArrayList<>();
        for (int y = 0; y < h; y++) {
            for (int z = 0; z < l; z++) {
                for (int x = 0; x < w; x++) {
                    if (!free[x + w * (z + l * y)]) {
                        continue;
                    }
                    if (boxes.size() == limit) {
                        return null;
                    }
                    int x2 = x;
                    while (x2 + 1 < w && free[x2 + 1 + w * (z + l * y)]) {
                        x2++;
                    }
                    int z2 = z;
                    while (z2 + 1 < l && full(free, w, l, x, x2, z2 + 1, y)) {
                        z2++;
                    }
                    int y2 = y;
                    while (y2 + 1 < h && layer(free, w, l, x, x2, z, z2, y2 + 1)) {
                        y2++;
                    }
                    for (int cy = y; cy <= y2; cy++) {
                        for (int cz = z; cz <= z2; cz++) {
                            for (int cx = x; cx <= x2; cx++) {
                                free[cx + w * (cz + l * cy)] = false;
                            }
                        }
                    }
                    boxes.add(new Box(new Vec3i(x * step, y * step, z * step), new Vec3i(
                            Math.min(size.x(), (x2 + 1) * step) - 1, Math.min(size.y(), (y2 + 1) * step) - 1,
                            Math.min(size.z(), (z2 + 1) * step) - 1)));
                }
            }
        }
        return boxes;
    }

    private static boolean full(boolean[] free, int w, int l, int x1, int x2, int z, int y) {
        for (int x = x1; x <= x2; x++) {
            if (!free[x + w * (z + l * y)]) {
                return false;
            }
        }
        return true;
    }

    private static boolean layer(boolean[] free, int w, int l, int x1, int x2, int z1, int z2, int y) {
        for (int z = z1; z <= z2; z++) {
            if (!full(free, w, l, x1, x2, z, y)) {
                return false;
            }
        }
        return true;
    }
}
