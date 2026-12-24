package me.ihqqq.core.model;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class Blueprint {

    private final Vec3i size;
    private final List<BlockState> palette;
    private final int[] indices;
    private final int blockCount;

    private Blueprint(Vec3i size, List<BlockState> palette, int[] indices) {
        this.size = size;
        this.palette = palette;
        this.indices = indices;
        int count = 0;
        for (int index : indices) {
            if (!palette.get(index).isAir()) {
                count++;
            }
        }
        this.blockCount = count;
    }

    public Vec3i size() {
        return size;
    }

    public List<BlockState> palette() {
        return palette;
    }

    /** Số block không phải không khí. */
    public int blockCount() {
        return blockCount;
    }

    public BlockState get(int x, int y, int z) {
        return palette.get(indices[index(size, x, y, z)]);
    }

    /** Bỏ các lớp chỉ toàn không khí ở sáu mặt, để tầng 1 là tầng có block đầu tiên. */
    public Blueprint trimmed() {
        if (blockCount == 0) {
            return this;
        }
        int minX = size.x(), minY = size.y(), minZ = size.z(), maxX = 0, maxY = 0, maxZ = 0;
        for (int y = 0; y < size.y(); y++) {
            for (int z = 0; z < size.z(); z++) {
                for (int x = 0; x < size.x(); x++) {
                    if (!get(x, y, z).isAir()) {
                        minX = Math.min(minX, x);
                        minY = Math.min(minY, y);
                        minZ = Math.min(minZ, z);
                        maxX = Math.max(maxX, x);
                        maxY = Math.max(maxY, y);
                        maxZ = Math.max(maxZ, z);
                    }
                }
            }
        }
        Builder builder = builder(new Vec3i(maxX - minX + 1, maxY - minY + 1, maxZ - minZ + 1));
        for (int y = minY; y <= maxY; y++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int x = minX; x <= maxX; x++) {
                    builder.set(x - minX, y - minY, z - minZ, get(x, y, z));
                }
            }
        }
        return builder.build();
    }

    private static int index(Vec3i size, int x, int y, int z) {
        if (x < 0 || y < 0 || z < 0 || x >= size.x() || y >= size.y() || z >= size.z()) {
            throw new IndexOutOfBoundsException(x + "," + y + "," + z + " ngoài " + size);
        }
        return x + size.x() * (z + size.z() * y);
    }

    public static Builder builder(Vec3i size) {
        return new Builder(size);
    }

    public static final class Builder {
        private final Vec3i size;
        private final List<BlockState> palette = new ArrayList<>(List.of(BlockState.AIR));
        private final Map<BlockState, Integer> lookup = new HashMap<>(Map.of(BlockState.AIR, 0));
        private final int[] indices;

        private Builder(Vec3i size) {
            if (size.x() <= 0 || size.y() <= 0 || size.z() <= 0) {
                throw new IllegalArgumentException("Kích thước phải dương: " + size);
            }
            this.size = size;
            this.indices = new int[Math.multiplyExact(Math.multiplyExact(size.x(), size.y()), size.z())];
        }

        public Builder set(int x, int y, int z, BlockState state) {
            indices[index(size, x, y, z)] = lookup.computeIfAbsent(state, s -> {
                palette.add(s);
                return palette.size() - 1;
            });
            return this;
        }

        public Blueprint build() {
            return new Blueprint(size, List.copyOf(palette), indices.clone());
        }
    }
}
