package me.ihqqq.core.service;

import me.ihqqq.core.model.Vec3i;

/** Đặt công trình ra phía trước người chơi: ô đang ngắm là giữa cạnh gần nhất. */
public final class Aiming {

    private Aiming() {
    }

    /** Điểm nhìn bao quát: lùi {@code back} và lên {@code up} block so với người chơi. */
    public record Vantage(double back, double up) {
    }

    public static Vantage vantage(Vec3i size) {
        double back = Math.max(8, Math.min(32, Math.max(size.x(), size.z()) * 0.75 + 4));
        double up = Math.max(6, Math.min(32, size.y() + back * 0.5));
        return new Vantage(back, up);
    }

    /** Hướng ngang của góc yaw Minecraft (0 = nam, tăng theo chiều kim đồng hồ). */
    public static String facing(float yaw) {
        return new String[]{"south", "west", "north", "east"}[Math.floorMod(Math.round(yaw / 90f), 4)];
    }

    private static final double CLOSEST = 3;

    /**
     * Quãng camera tiến (dương) hoặc lùi (âm) cho một nấc lăn chuột. Càng gần mục tiêu bước càng nhỏ
     * để canh từng block.
     *
     * @param distance khoảng cách tới block đang nhìn
     */
    public static double zoomStep(double distance, boolean in) {
        double step = Math.max(1, Math.min(6, distance * 0.3));
        return in ? Math.max(0, Math.min(step, distance - CLOSEST)) : -step;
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
