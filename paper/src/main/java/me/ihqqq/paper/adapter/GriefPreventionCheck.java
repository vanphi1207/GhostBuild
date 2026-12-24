package me.ihqqq.paper.adapter;

import me.ihqqq.core.model.Box;
import me.ihqqq.core.model.Vec3i;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.ClaimPermission;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.HashSet;
import java.util.Set;

public final class GriefPreventionCheck implements AreaCheck {

    @Override
    public boolean allows(Player player, World world, Box box) {
        GriefPrevention plugin = GriefPrevention.instance;
        if (!plugin.claimsEnabledForWorld(world)) {
            return true;
        }
        Set<Claim> claims = new HashSet<>();
        for (int x = box.min().x() >> 4; x <= box.max().x() >> 4; x++) {
            for (int z = box.min().z() >> 4; z <= box.max().z() >> 4; z++) {
                claims.addAll(plugin.dataStore.getClaims(x, z));
            }
        }
        for (Claim claim : claims) {
            if (!allows(player, world, box, claim)) {
                return false;
            }
            for (Claim child : claim.children) {
                if (!allows(player, world, box, child)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean allows(Player player, World world, Box box, Claim claim) {
        Location low = claim.getLesserBoundaryCorner();
        Location high = claim.getGreaterBoundaryCorner();
        if (!world.equals(low.getWorld())) {
            return true;
        }
        Box area = new Box(new Vec3i(low.getBlockX(), low.getBlockY(), low.getBlockZ()),
                new Vec3i(high.getBlockX(), Integer.MAX_VALUE, high.getBlockZ()));
        return box.overlap(area).isEmpty()
                || claim.checkPermission(player, ClaimPermission.Build, null) == null;
    }
}
