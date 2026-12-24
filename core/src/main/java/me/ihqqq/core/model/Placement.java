package me.ihqqq.core.model;

import me.ihqqq.core.transform.Mirror;
import me.ihqqq.core.transform.Rotation;

import java.util.UUID;

public record Placement(String blueprintId, UUID world, Vec3i origin, Mirror mirror, Rotation rotation, int layer) {

    public static final int ALL_LAYERS = -1;

    public Placement withOrigin(Vec3i value) {
        return new Placement(blueprintId, world, value, mirror, rotation, layer);
    }

    public Placement withLayer(int value) {
        return new Placement(blueprintId, world, origin, mirror, rotation, value);
    }

    public Placement withTransform(Mirror newMirror, Rotation newRotation, Vec3i newOrigin) {
        return new Placement(blueprintId, world, newOrigin, newMirror, newRotation, layer);
    }
}
