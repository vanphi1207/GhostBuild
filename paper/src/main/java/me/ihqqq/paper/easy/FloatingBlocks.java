package me.ihqqq.paper.easy;

import com.destroystokyo.paper.event.block.BlockDestroyEvent;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.Material;
import org.bukkit.entity.FallingBlock;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Giữ các block Easy Place đặt khi chưa có điểm tựa, đến khi có block đỡ.
 * Chỉ nhớ trong bộ nhớ: sau khi khởi động lại, block chưa được đỡ có thể rơi khi bị cập nhật.
 */
public final class FloatingBlocks implements Listener {

    private static final int LIMIT = 20_000;

    private record Spot(UUID world, int x, int y, int z) {
        static Spot of(Block block) {
            return new Spot(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
        }
    }

    private final Map<Spot, Material> held = new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Spot, Material> eldest) {
            return size() > LIMIT;
        }
    };

    static boolean supported(Block block, BlockData data) {
        return data.getMaterial().hasGravity()
                ? !block.getRelative(BlockFace.DOWN).isReplaceable()
                : data.isSupported(block);
    }

    void hold(Block block, Material material) {
        held.put(Spot.of(block), material);
    }

    void release(Block block) {
        held.remove(Spot.of(block));
    }

    private void keep(Block block, Cancellable event) {
        if (held.isEmpty()) {
            return;
        }
        Spot spot = Spot.of(block);
        Material expected = held.get(spot);
        if (expected == null) {
            return;
        }
        // Đã bị thay bằng block khác hoặc đã có điểm tựa thì trả về luật bình thường
        if (block.getType() != expected || supported(block, block.getBlockData())) {
            held.remove(spot);
        } else {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPhysics(BlockPhysicsEvent event) {
        keep(event.getBlock(), event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDestroy(BlockDestroyEvent event) {
        keep(event.getBlock(), event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onFall(EntityChangeBlockEvent event) {
        if (event.getEntity() instanceof FallingBlock) {
            keep(event.getBlock(), event);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        release(event.getBlock());
    }
}
