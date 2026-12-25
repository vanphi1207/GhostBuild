package me.ihqqq.paper.render;

import me.ihqqq.core.model.Vec3i;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/** Góc nhìn bao quát trong lúc ngắm vị trí. Chỉ gọi trên luồng chính. */
public interface AimCamera {
    boolean active(Player player);

    void start(Player player, Vec3i size);

    /** Giữ camera quanh điểm nhìn. */
    void leash(Player player);

    void end(Player player);

    void endAll();

    /** Mắt và hướng nhìn mà người chơi đang thấy. */
    default Location eye(Player player) {
        return player.getEyeLocation();
    }
}
