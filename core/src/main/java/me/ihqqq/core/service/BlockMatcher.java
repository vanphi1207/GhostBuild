package me.ihqqq.core.service;

import me.ihqqq.core.model.BlockState;

import java.util.Objects;
import java.util.Set;

public final class BlockMatcher {

    private static final Set<String> PLACED_BY_PLAYER =
            Set.of("facing", "half", "axis", "rotation", "face", "hinge", "type", "orientation", "attachment",
                    "layers", "candles", "pickles", "eggs", "flower_amount", "segment_amount");

    private BlockMatcher() {
    }

    public static boolean matches(BlockState target, BlockState actual) {
        if (!target.id().equals(actual.id())) {
            return false;
        }
        return target.properties().entrySet().stream()
                .filter(e -> PLACED_BY_PLAYER.contains(e.getKey()))
                // Rương đơn/đôi tự ghép theo block bên cạnh
                .filter(e -> !(e.getKey().equals("type") && target.properties().containsKey("waterlogged")
                        && Set.of("single", "left", "right").contains(e.getValue())))
                .allMatch(e -> Objects.equals(e.getValue(), actual.properties().get(e.getKey())));
    }
}
