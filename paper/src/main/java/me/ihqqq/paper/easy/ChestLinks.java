package me.ihqqq.paper.easy;

import me.ihqqq.core.config.EasyPlaceSettings;
import me.ihqqq.core.model.Box;
import me.ihqqq.core.model.Vec3i;
import me.ihqqq.paper.Messages;
import me.ihqqq.paper.render.PlacementController;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Container;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.DoubleChestInventory;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Rương người chơi tự liên kết. Chỉ giữ trong bộ nhớ, và mỗi lần lấy đồ đều kiểm tra lại quyền mở.
 */
public final class ChestLinks {

    private final PlacementController placements;
    private final Supplier<Messages> messages;
    private final Supplier<EasyPlaceSettings> settings;
    private final Map<UUID, Set<Location>> links = new HashMap<>();
    /** Đang phát event giả để hỏi quyền; Easy Place phải bỏ qua event đó. */
    private boolean probing;

    public ChestLinks(PlacementController placements, Supplier<Messages> messages,
                      Supplier<EasyPlaceSettings> settings) {
        this.placements = placements;
        this.messages = messages;
        this.settings = settings;
    }

    boolean probing() {
        return probing;
    }

    public void toggle(Player player) {
        if (!settings.get().chests()) {
            messages.get().send(player, "feature-disabled");
            return;
        }
        Block block = player.getTargetBlockExact(5);
        if (block == null || !(block.getState() instanceof Container)) {
            messages.get().send(player, "chest-look");
            return;
        }
        Set<Location> mine = links.computeIfAbsent(player.getUniqueId(), id -> new LinkedHashSet<>());
        if (mine.remove(block.getLocation())) {
            messages.get().send(player, "chest-removed", "count", Integer.toString(mine.size()));
            return;
        }
        var build = placements.build(player.getUniqueId()).orElse(null);
        if (build == null) {
            messages.get().send(player, "progress-unavailable");
        } else if (mine.size() >= settings.get().maxChests()) {
            messages.get().send(player, "chest-limit", "count", Integer.toString(mine.size()));
        } else if (!near(block, build)) {
            messages.get().send(player, "chest-far", "radius", Integer.toString(settings.get().chestRadius()));
        } else if (!canOpen(player, block)) {
            messages.get().send(player, "chest-denied");
        } else {
            mine.add(block.getLocation());
            messages.get().send(player, "chest-added", "count", Integer.toString(mine.size()));
        }
    }

    public void clear(Player player) {
        links.remove(player.getUniqueId());
        messages.get().send(player, "chest-cleared");
    }

    void forget(UUID player) {
        links.remove(player);
    }

    /** Kho đồ của các rương đang dùng được: gần công trình, đã nạp, không khóa, được phép mở. */
    List<Inventory> usable(Player player) {
        return inventories(player, permitted(player));
    }

    /** Vị trí các rương liên kết hiện được phép mở. Có phát event hỏi quyền nên đừng gọi mỗi tick. */
    List<Location> permitted(Player player) {
        List<Location> result = new ArrayList<>();
        var build = placements.build(player.getUniqueId()).orElse(null);
        if (build == null || !settings.get().chests()) {
            return result;
        }
        for (Location location : links.getOrDefault(player.getUniqueId(), Set.of())) {
            Container container = loaded(player, location);
            if (container != null && near(location.getBlock(), build) && canOpen(player, location.getBlock())) {
                result.add(location);
            }
        }
        return result;
    }

    /** Đọc kho đồ ngay lúc này; không được giữ lại qua tick khác. */
    List<Inventory> inventories(Player player, List<Location> allowed) {
        List<Inventory> result = new ArrayList<>();
        Set<Location> seen = new HashSet<>();
        Set<Location> linked = links.getOrDefault(player.getUniqueId(), Set.of());
        for (Location location : allowed) {
            Container container = linked.contains(location) ? loaded(player, location) : null;
            if (container == null || container.isLocked()) {
                continue;
            }
            Inventory inventory = container.getInventory();
            // Hai nửa rương đôi là cùng một kho, đếm hai lần sẽ cho đặt thiếu vật liệu
            Location key = inventory instanceof DoubleChestInventory pair
                    ? pair.getLeftSide().getLocation() : location;
            if (seen.add(key)) {
                result.add(inventory);
            }
        }
        return result;
    }

    private static Container loaded(Player player, Location location) {
        if (!player.getWorld().equals(location.getWorld())
                || !location.getWorld().isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)) {
            return null;
        }
        // false: không chụp bản sao toàn bộ dữ liệu rương
        return location.getBlock().getState(false) instanceof Container container ? container : null;
    }

    boolean allowUnsupported() {
        return settings.get().allowUnsupported();
    }

    /** Số vật phẩm thường trong các rương, để hiện ở danh sách vật liệu. */
    public int count(Player player, Material material) {
        int total = 0;
        for (Inventory inventory : usable(player)) {
            total += countIn(inventory, material);
        }
        return total;
    }

    static int countIn(Inventory inventory, Material material) {
        int total = 0;
        for (ItemStack stack : inventory.getStorageContents()) {
            if (plain(stack, material)) {
                total += stack.getAmount();
            }
        }
        return total;
    }

    /** Vật phẩm có tên, dữ liệu riêng hay đồ chứa bên trong không bao giờ bị lấy. */
    static boolean plain(ItemStack stack, Material material) {
        return stack != null && stack.getType() == material && !stack.hasItemMeta();
    }

    private boolean near(Block block, PlacementController.Build build) {
        if (!block.getWorld().getUID().equals(build.world())) {
            return false;
        }
        int r = settings.get().chestRadius();
        Box box = Box.of(build.origin(), build.view().size());
        Vec3i min = box.min();
        Vec3i max = box.max();
        return block.getX() >= min.x() - r && block.getX() <= max.x() + r
                && block.getY() >= min.y() - r && block.getY() <= max.y() + r
                && block.getZ() >= min.z() - r && block.getZ() <= max.z() + r;
    }

    /** Hỏi các plugin bảo vệ bằng event tương tác, giống như người chơi bấm mở rương. */
    private boolean canOpen(Player player, Block block) {
        if (block.getState() instanceof Container container && container.isLocked()) {
            return false;
        }
        PlayerInteractEvent event = new PlayerInteractEvent(player, Action.RIGHT_CLICK_BLOCK,
                new ItemStack(Material.AIR), block, BlockFace.UP, EquipmentSlot.HAND);
        probing = true;
        try {
            Bukkit.getPluginManager().callEvent(event);
        } finally {
            probing = false;
        }
        return event.useInteractedBlock() != Event.Result.DENY;
    }
}
