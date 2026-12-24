package me.ihqqq.paper.protect;

import me.ihqqq.api.event.PlacementCheckEvent;
import me.ihqqq.core.model.Box;
import me.ihqqq.paper.adapter.AreaCheck;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class ProtectionGuard {

    private final List<AreaCheck> checks;
    private final BooleanSupplier enabled;
    private final Logger logger;

    public ProtectionGuard(List<AreaCheck> checks, BooleanSupplier enabled, Logger logger) {
        this.checks = List.copyOf(checks);
        this.enabled = enabled;
        this.logger = logger;
    }

    public boolean allows(Player player, String blueprintId, World world, Box box) {
        if (!enabled.getAsBoolean() || player.hasPermission("ghostbuild.bypass.protection")) {
            return true;
        }
        for (AreaCheck check : checks) {
            try {
                if (!check.allows(player, world, box)) {
                    return false;
                }
            } catch (RuntimeException | LinkageError e) {
                logger.log(Level.SEVERE, "Lỗi khi kiểm tra " + check.getClass().getSimpleName(), e);
                return false;
            }
        }
        PlacementCheckEvent event = new PlacementCheckEvent(player, blueprintId,
                new Location(world, box.min().x(), box.min().y(), box.min().z()),
                new Location(world, box.max().x(), box.max().y(), box.max().z()));
        Bukkit.getPluginManager().callEvent(event);
        return !event.isCancelled();
    }
}
