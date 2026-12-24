package me.ihqqq.paper.easy;

import com.destroystokyo.paper.event.block.BlockDestroyEvent;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Bed;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.block.data.type.TrapDoor;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;


public final class FloatingBlocks implements Listener {

    private final Plugin plugin;

    public FloatingBlocks(Plugin plugin) {
        this.plugin = plugin;
    }

    static boolean supported(Block block, BlockData data) {
        return data.getMaterial().hasGravity()
                ? !block.getRelative(BlockFace.DOWN).isReplaceable()
                : data.isSupported(block);
    }

    private NamespacedKey key(Block block) {
        return new NamespacedKey(plugin,
                "float_" + (block.getX() & 15) + "_" + block.getY() + "_" + (block.getZ() & 15));
    }

    void hold(Block block, Material material) {
        block.getChunk().getPersistentDataContainer()
                .set(key(block), PersistentDataType.STRING, material.getKey().toString());
    }

    void release(Block block) {
        PersistentDataContainer data = block.getChunk().getPersistentDataContainer();
        if (!data.isEmpty()) {
            data.remove(key(block));
        }
    }

    private boolean held(Block block) {
        PersistentDataContainer data = block.getChunk().getPersistentDataContainer();
        if (data.isEmpty()) {
            return false;
        }
        NamespacedKey key = key(block);
        String expected = data.get(key, PersistentDataType.STRING);
        if (expected == null) {
            return false;
        }
        if (!expected.equals(block.getType().getKey().toString())) {
            data.remove(key);
            return false;
        }
        return true;
    }

    private void keepFloating(Block block, Cancellable event) {
        if (held(block) && !supported(block, block.getBlockData())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPhysics(BlockPhysicsEvent event) {
        keepFloating(event.getBlock(), event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDestroy(BlockDestroyEvent event) {
        keepFloating(event.getBlock(), event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityChange(EntityChangeBlockEvent event) {
        if (event.getEntity() instanceof FallingBlock) {
            keepFloating(event.getBlock(), event);
        } else if (!(event.getEntity() instanceof Player) && held(event.getBlock())) {
            event.setCancelled(true); // enderman, wither...
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(this::held);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(this::held);
    }

    @EventHandler(ignoreCancelled = true)
    public void onExtend(BlockPistonExtendEvent event) {
        if (event.getBlocks().stream().anyMatch(this::held)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onRetract(BlockPistonRetractEvent event) {
        if (event.getBlocks().stream().anyMatch(this::held)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFlow(BlockFromToEvent event) {
        if (held(event.getToBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        if (held(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        release(block);
        BlockData data = block.getBlockData();
        BlockFace other = null;
        if (data instanceof Bed bed) {
            other = bed.getPart() == Bed.Part.HEAD ? bed.getFacing().getOppositeFace() : bed.getFacing();
        } else if (data instanceof Bisected half && !(data instanceof Stairs) && !(data instanceof TrapDoor)) {
            other = half.getHalf() == Bisected.Half.TOP ? BlockFace.DOWN : BlockFace.UP;
        }
        if (other != null && block.getRelative(other).getType() == block.getType()) {
            release(block.getRelative(other));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        release(event.getBlockPlaced());
    }
}