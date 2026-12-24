package me.ihqqq.paper.adapter;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.LocalPlayer;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.protection.regions.RegionContainer;
import com.sk89q.worldguard.protection.regions.RegionQuery;
import me.ihqqq.core.model.Box;
import me.ihqqq.core.model.Vec3i;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * Chỉ tạo khi server có WorldGuard. Hỏi quyền xây tại các góc và tâm của công trình và của
 * phần giao với từng region. Region đa giác chỉ được kiểm tra gần đúng theo hộp bao.
 */
public final class WorldGuardCheck implements AreaCheck {

    @Override
    public boolean allows(Player player, World world, Box box) {
        LocalPlayer local = WorldGuardPlugin.inst().wrapPlayer(player);
        var adapted = BukkitAdapter.adapt(world);
        if (WorldGuard.getInstance().getPlatform().getSessionManager().hasBypass(local, adapted)) {
            return true;
        }
        RegionContainer container = WorldGuard.getInstance().getPlatform().getRegionContainer();
        RegionManager manager = container.get(adapted);
        if (manager == null) {
            return true;
        }
        List<Vec3i> points = new ArrayList<>(box.samples());
        ProtectedCuboidRegion area = new ProtectedCuboidRegion("ghostbuild_check", true,
                BlockVector3.at(box.min().x(), box.min().y(), box.min().z()),
                BlockVector3.at(box.max().x(), box.max().y(), box.max().z()));
        for (ProtectedRegion region : manager.getApplicableRegions(area)) {
            BlockVector3 low = region.getMinimumPoint();
            BlockVector3 high = region.getMaximumPoint();
            box.overlap(new Box(new Vec3i(low.x(), low.y(), low.z()), new Vec3i(high.x(), high.y(), high.z())))
                    .ifPresent(shared -> points.addAll(shared.samples()));
        }
        RegionQuery query = container.createQuery();
        for (Vec3i p : points) {
            if (!query.testBuild(BukkitAdapter.adapt(new Location(world, p.x(), p.y(), p.z())), local)) {
                return false;
            }
        }
        return true;
    }
}
