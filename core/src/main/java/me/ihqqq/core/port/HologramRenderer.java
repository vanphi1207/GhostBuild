package me.ihqqq.core.port;

import me.ihqqq.core.model.BlockState;
import me.ihqqq.core.model.Vec3i;

import java.util.UUID;

public interface HologramRenderer<H> {
    boolean needed(UUID viewer, Vec3i position, BlockState state);

    H spawn(UUID viewer, Vec3i position, BlockState state);

    boolean alive(H handle);

    void remove(H handle);
}
