package me.ihqqq.core.service;

import me.ihqqq.core.model.Vec3i;

/** Đặt công trình ra phía trước người chơi: ô đang ngắm là giữa cạnh gần nhất. */
public final class Aiming {

    private Aiming() {
    }

    /** @param facing north, south, east hoặc west */
    public static Vec3i origin(Vec3i target, Vec3i size, String facing) {
        int centeredX = target.x() - size.x() / 2;
        int centeredZ = target.z() - size.z() / 2;
        return switch (facing) {
            case "north" -> new Vec3i(centeredX, target.y(), target.z() - size.z() + 1);
            case "south" -> new Vec3i(centeredX, target.y(), target.z());
            case "west" -> new Vec3i(target.x() - size.x() + 1, target.y(), centeredZ);
            case "east" -> new Vec3i(target.x(), target.y(), centeredZ);
            default -> new Vec3i(centeredX, target.y(), centeredZ);
        };
    }
}
