package me.ihqqq.core.port;

import me.ihqqq.core.model.Vec3i;

import java.util.List;
import java.util.UUID;

/** Rương đã liên kết của từng người. Chặn luồng, không gọi trên luồng chính. */
public interface ChestStore {

    /** {@code token} phải khớp mã ghi trong rương, để rương khác đặt vào cùng chỗ không được nhận. */
    record Link(UUID world, Vec3i position, String token) {
    }

    List<Link> chests(UUID player);

    void link(UUID player, Link link);

    void unlink(UUID player, UUID world, Vec3i position);

    void unlinkAll(UUID player);
}
