package me.ihqqq.core.transform;

import me.ihqqq.core.model.BlockState;
import me.ihqqq.core.model.Blueprint;
import me.ihqqq.core.model.Box;
import me.ihqqq.core.model.Vec3i;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public record Transform(Mirror mirror, Rotation rotation) {

    private static final List<String> CLOCKWISE = List.of("north", "east", "south", "west");
    private static final List<String> CURVES = List.of("south_east", "south_west", "north_west", "north_east");

    public Vec3i size(Vec3i original) {
        return rotation.quarterTurns() % 2 == 0 ? original : new Vec3i(original.z(), original.y(), original.x());
    }

    public Vec3i position(Vec3i pos, Vec3i original) {
        int x = mirror == Mirror.X ? original.x() - 1 - pos.x() : pos.x();
        int z = mirror == Mirror.Z ? original.z() - 1 - pos.z() : pos.z();
        int width = original.x();
        int length = original.z();
        for (int i = 0; i < rotation.quarterTurns(); i++) {
            int nextX = length - 1 - z;
            z = x;
            x = nextX;
            int swap = width;
            width = length;
            length = swap;
        }
        return new Vec3i(x, pos.y(), z);
    }

    /** Xoay và lật một hộp trong tọa độ của bản gốc. */
    public Box box(Box box, Vec3i original) {
        Vec3i a = position(box.min(), original);
        Vec3i b = position(box.max(), original);
        return new Box(new Vec3i(Math.min(a.x(), b.x()), a.y(), Math.min(a.z(), b.z())),
                new Vec3i(Math.max(a.x(), b.x()), b.y(), Math.max(a.z(), b.z())));
    }

    public String direction(String direction) {
        int index = CLOCKWISE.indexOf(direction);
        if (index < 0) {
            return direction;
        }
        boolean eastWest = index % 2 == 1;
        if ((mirror == Mirror.X && eastWest) || (mirror == Mirror.Z && !eastWest)) {
            index = (index + 2) % 4;
        }
        return CLOCKWISE.get((index + rotation.quarterTurns()) % 4);
    }

    public BlockState state(BlockState state) {
        if (state.properties().isEmpty()) {
            return state;
        }
        Map<String, String> result = new TreeMap<>();
        state.properties().forEach((key, value) -> {
            // Khóa north/east/south/west (hàng rào, tường, redstone, dây leo)
            if (CLOCKWISE.contains(key)) {
                result.put(direction(key), value);
            } else {
                result.put(key, value(key, value));
            }
        });
        return new BlockState(state.id(), result);
    }

    private String value(String key, String value) {
        return switch (key) {
            case "facing" -> direction(value);
            case "axis" -> rotation.quarterTurns() % 2 == 1 && !value.equals("y")
                    ? (value.equals("x") ? "z" : "x") : value;
            case "rotation" -> rotation16(value);
            case "shape" -> shape(value);
            case "hinge" -> swapSides(value);
            case "type", "side_chain" -> swapSides(value);
            case "orientation" -> {
                String[] parts = value.split("_");
                yield direction(parts[0]) + "_" + direction(parts[1]);
            }
            default -> value;
        };
    }

    private String swapSides(String value) {
        if (mirror == Mirror.NONE) {
            return value;
        }
        return switch (value) {
            case "left" -> "right";
            case "right" -> "left";
            default -> value;
        };
    }

    private String rotation16(String value) {
        int r = Integer.parseInt(value);
        if (mirror == Mirror.X) {
            r = (16 - r) % 16;
        } else if (mirror == Mirror.Z) {
            r = (24 - r) % 16;
        }
        return Integer.toString((r + 4 * rotation.quarterTurns()) % 16);
    }

    private String shape(String value) {
        // Cầu thang: trái/phải tương đối với facing, chỉ đổi khi lật
        if (value.startsWith("inner_") || value.startsWith("outer_")) {
            String side = value.substring(6);
            return value.substring(0, 6) + swapSides(side);
        }
        if (value.equals("straight")) {
            return value;
        }
        if (value.startsWith("ascending_")) {
            return "ascending_" + direction(value.substring(10));
        }
        String[] parts = value.split("_");
        String a = direction(parts[0]);
        String b = direction(parts[1]);
        if (CURVES.contains(a + "_" + b)) {
            return a + "_" + b;
        }
        if (CURVES.contains(b + "_" + a)) {
            return b + "_" + a;
        }
        return a.equals("north") || a.equals("south") ? "north_south" : "east_west";
    }

    public Blueprint apply(Blueprint source) {
        Vec3i original = source.size();
        Blueprint.Builder builder = Blueprint.builder(size(original));
        for (int y = 0; y < original.y(); y++) {
            for (int z = 0; z < original.z(); z++) {
                for (int x = 0; x < original.x(); x++) {
                    Vec3i to = position(new Vec3i(x, y, z), original);
                    builder.set(to.x(), to.y(), to.z(), state(source.get(x, y, z)));
                }
            }
        }
        return builder.build();
    }
}
