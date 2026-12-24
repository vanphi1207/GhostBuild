package me.ihqqq.core.service;

import me.ihqqq.core.model.BlockState;

import java.util.Set;

public final class MaterialUnits {

    private static final Set<String> COUNTED = Set.of("pickles", "candles", "eggs", "layers",
            "flower_amount", "segment_amount");
    private static final Set<String> MULTIFACE = Set.of("minecraft:vine", "minecraft:glow_lichen",
            "minecraft:sculk_vein", "minecraft:resin_clump");
    private static final Set<String> FACES = Set.of("north", "south", "east", "west", "up", "down");

    private MaterialUnits() {
    }

    public static int of(BlockState state) {
        var p = state.properties();
        if ("upper".equals(p.get("half")) || "head".equals(p.get("part"))
                || state.id().equals("minecraft:piston_head") || state.id().equals("minecraft:moving_piston")) {
            return 0;
        }
        // Chỉ nguồn nước hoặc dung nham mới cần xô
        if (state.id().equals("minecraft:water") || state.id().equals("minecraft:lava")) {
            return "0".equals(p.getOrDefault("level", "0")) ? 1 : 0;
        }
        if ("double".equals(p.get("type")) && state.id().endsWith("_slab")) {
            return 2;
        }
        if (MULTIFACE.contains(state.id())) {
            return (int) Math.max(1, p.entrySet().stream()
                    .filter(e -> FACES.contains(e.getKey()) && e.getValue().equals("true")).count());
        }
        for (String key : COUNTED) {
            if (p.containsKey(key)) {
                return Integer.parseInt(p.get(key));
            }
        }
        return 1;
    }
}
