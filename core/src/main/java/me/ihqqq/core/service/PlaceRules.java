package me.ihqqq.core.service;

import me.ihqqq.core.model.BlockState;
import me.ihqqq.core.model.Vec3i;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/** Luật của Easy Place: block nào được đặt giúp và đặt với trạng thái nào. */
public final class PlaceRules {

    /** Chỉ hướng, hình dạng và phần đã trả bằng vật phẩm. Trạng thái khác giữ mặc định. */
    private static final Set<String> KEPT = Set.of("facing", "half", "axis", "rotation", "face", "hinge",
            "type", "orientation", "attachment", "shape", "open", "part", "layers", "candles", "pickles",
            "eggs", "flower_amount", "segment_amount", "north", "south", "east", "west", "up", "down",
            "hanging", "vertical_direction");

    private static final Set<String> REFUSED = Set.of("minecraft:water", "minecraft:lava", "minecraft:fire",
            "minecraft:soul_fire", "minecraft:powder_snow", "minecraft:farmland", "minecraft:dirt_path",
            "minecraft:piston_head", "minecraft:moving_piston");

    private static final Map<String, Vec3i> HORIZONTAL = Map.of("north", new Vec3i(0, 0, -1),
            "south", new Vec3i(0, 0, 1), "east", new Vec3i(1, 0, 0), "west", new Vec3i(-1, 0, 0));

    private PlaceRules() {
    }

    /** Trạng thái sẽ đặt, rỗng nếu người chơi phải tự làm (nước, đất đã xới, cây trong chậu...). */
    public static Optional<BlockState> placeable(BlockState target) {
        String id = target.id();
        if (target.isAir() || REFUSED.contains(id) || id.startsWith("minecraft:potted_")
                || id.endsWith("_cauldron")) {
            return Optional.empty();
        }
        Map<String, String> result = new TreeMap<>();
        target.properties().forEach((key, value) -> {
            if (KEPT.contains(key)) {
                result.put(key, value);
            }
        });
        // Một số block mặc định ngập nước, phải ghi rõ để không tạo nước miễn phí
        if (target.properties().containsKey("waterlogged")) {
            result.put("waterlogged", "false");
        }
        // Lá do người chơi đặt không bị rụng
        if (target.properties().containsKey("persistent")) {
            result.put("persistent", "true");
        }
        return Optional.of(new BlockState(id, result));
    }

    /** Từ nửa trên cửa hoặc đầu giường đi tới ô chính; ô khác trả về (0,0,0). */
    public static Vec3i toPrimary(BlockState state) {
        if ("upper".equals(state.properties().get("half"))) {
            return new Vec3i(0, -1, 0);
        }
        if ("head".equals(state.properties().get("part"))) {
            Vec3i facing = HORIZONTAL.getOrDefault(state.properties().get("facing"), new Vec3i(0, 0, 0));
            return new Vec3i(-facing.x(), 0, -facing.z());
        }
        return new Vec3i(0, 0, 0);
    }

    /** Vị trí ô thứ hai so với ô chính, nếu block chiếm hai ô. */
    public static Optional<Vec3i> secondary(BlockState primary) {
        if ("lower".equals(primary.properties().get("half"))) {
            return Optional.of(new Vec3i(0, 1, 0));
        }
        if ("foot".equals(primary.properties().get("part"))) {
            return Optional.ofNullable(HORIZONTAL.get(primary.properties().get("facing")));
        }
        return Optional.empty();
    }
}
