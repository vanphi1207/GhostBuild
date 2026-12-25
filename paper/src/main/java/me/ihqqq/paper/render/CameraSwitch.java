package me.ihqqq.paper.render;

import me.ihqqq.core.config.AimSettings;
import me.ihqqq.core.model.Vec3i;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.function.Supplier;

/** Chọn camera theo config; không có PacketEvents thì dùng dịch chuyển thật. */
public final class CameraSwitch implements AimCamera {

    private final AimCamera packet;
    private final AimCamera teleport;
    private final Supplier<AimSettings> settings;

    /** @param packet null nếu server không có PacketEvents */
    public CameraSwitch(AimCamera packet, AimCamera teleport, Supplier<AimSettings> settings) {
        this.packet = packet;
        this.teleport = teleport;
        this.settings = settings;
    }

    private AimCamera current(Player player) {
        return packet != null && packet.active(player) ? packet : teleport;
    }

    @Override
    public boolean active(Player player) {
        return current(player).active(player);
    }

    @Override
    public void start(Player player, Vec3i size) {
        AimSettings.Camera mode = settings.get().camera();
        if (mode == AimSettings.Camera.OFF || active(player)) {
            return;
        }
        (mode == AimSettings.Camera.PACKET && packet != null ? packet : teleport).start(player, size);
    }

    @Override
    public void leash(Player player) {
        current(player).leash(player);
    }

    @Override
    public void end(Player player) {
        current(player).end(player);
    }

    @Override
    public void endAll() {
        if (packet != null) {
            packet.endAll();
        }
        teleport.endAll();
    }

    @Override
    public Location eye(Player player) {
        return current(player).eye(player);
    }
}
