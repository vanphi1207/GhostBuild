package me.ihqqq.paper.easy;

import me.ihqqq.core.config.EasyPlaceSettings;
import me.ihqqq.core.model.Box;
import me.ihqqq.core.model.Vec3i;
import me.ihqqq.core.port.ChestStore;
import me.ihqqq.paper.Messages;
import me.ihqqq.paper.adapter.Scheduler;
import me.ihqqq.paper.render.PlacementController;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Container;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.DoubleChestInventory;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Rương người chơi tự liên kết, lưu trong database. Mỗi lần lấy đồ đều kiểm tra lại quyền mở
 * và mã trong rương.
 */
public final class ChestLinks implements Listener {

    private record Spot(UUID world, Vec3i position) {
        private static Spot of(Block block) {
            return new Spot(block.getWorld().getUID(), new Vec3i(block.getX(), block.getY(), block.getZ()));
        }
    }

    private final PlacementController placements;
    private final Supplier<Messages> messages;
    private final Supplier<EasyPlaceSettings> settings;
    private final ChestStore store;
    private final Executor db;
    private final Scheduler scheduler;
    private final Logger logger;
    private final NamespacedKey tokenKey;
    /** Vị trí rương và mã của nó, cho người đang online. */
    private final Map<UUID, Map<Spot, String>> links = new HashMap<>();
    /** Người đang chờ đọc database. */
    private final Set<UUID> loading = new HashSet<>();
    /** Đang phát event giả để hỏi quyền; Easy Place phải bỏ qua event đó. */
    private boolean probing;

    public ChestLinks(Plugin plugin, PlacementController placements, Supplier<Messages> messages,
                      Supplier<EasyPlaceSettings> settings, ChestStore store, Executor db, Scheduler scheduler) {
        this.placements = placements;
        this.messages = messages;
        this.settings = settings;
        this.store = store;
        this.db = db;
        this.scheduler = scheduler;
        this.logger = plugin.getLogger();
        this.tokenKey = new NamespacedKey(plugin, "chest_link");
    }

    boolean probing() {
        return probing;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        load(event.getPlayer());
    }

    /** Đọc liên kết đã lưu. Gọi khi vào server hoặc khi plugin được nạp lại. */
    public void load(Player player) {
        UUID id = player.getUniqueId();
        loading.add(id);
        CompletableFuture.supplyAsync(() -> store.chests(id), db)
                .whenComplete((saved, error) -> scheduler.global(() -> {
                    // Đã thoát hoặc đã /gb chest clear trong lúc chờ thì bỏ kết quả
                    if (!loading.remove(id)) {
                        return;
                    }
                    if (error != null) {
                        logger.log(Level.SEVERE, "Không đọc được liên kết rương", error);
                        return;
                    }
                    Map<Spot, String> mine = links.computeIfAbsent(id, key -> new LinkedHashMap<>());
                    saved.forEach(link -> mine.putIfAbsent(new Spot(link.world(), link.position()), link.token()));
                }));
    }

    public void toggle(Player player) {
        if (!settings.get().chests()) {
            messages.get().send(player, "feature-disabled");
            return;
        }
        Block block = player.getTargetBlockExact(5);
        if (block == null || !(block.getState(false) instanceof Container container)) {
            messages.get().send(player, "chest-look");
            return;
        }
        UUID id = player.getUniqueId();
        Map<Spot, String> mine = links.computeIfAbsent(id, key -> new LinkedHashMap<>());
        Spot spot = Spot.of(block);
        String linked = mine.get(spot);
        // Liên kết cũ của một rương khác từng đứng đây thì coi như chưa có
        if (linked != null && linked.equals(token(container))) {
            unlink(id, spot);
            messages.get().send(player, "chest-removed", "count", Integer.toString(mine.size()));
            return;
        }
        if (linked != null) {
            unlink(id, spot);
        }
        var build = placements.build(id).orElse(null);
        if (build == null) {
            messages.get().send(player, "progress-unavailable");
        } else if (mine.size() >= settings.get().maxChests()) {
            messages.get().send(player, "chest-limit", "count", Integer.toString(mine.size()));
        } else if (!near(block, build)) {
            messages.get().send(player, "chest-far", "radius", Integer.toString(settings.get().chestRadius()));
        } else if (!canOpen(player, block)) {
            messages.get().send(player, "chest-denied");
        } else {
            String token = tag(block);
            mine.put(spot, token);
            write(() -> store.link(id, new ChestStore.Link(spot.world(), spot.position(), token)));
            messages.get().send(player, "chest-added", "count", Integer.toString(mine.size()));
        }
    }

    public void clear(Player player) {
        UUID id = player.getUniqueId();
        loading.remove(id);
        links.remove(id);
        write(() -> store.unlinkAll(id));
        messages.get().send(player, "chest-cleared");
    }

    /** Chỉ bỏ khỏi bộ nhớ, database vẫn giữ. */
    void forget(UUID player) {
        loading.remove(player);
        links.remove(player);
    }

    private void unlink(UUID player, Spot spot) {
        links.getOrDefault(player, new HashMap<>()).remove(spot);
        write(() -> store.unlink(player, spot.world(), spot.position()));
    }

    private void write(Runnable work) {
        db.execute(() -> {
            try {
                work.run();
            } catch (RuntimeException e) {
                logger.log(Level.SEVERE, "Không lưu được liên kết rương", e);
            }
        });
    }

    private String token(Container container) {
        return container.getPersistentDataContainer().get(tokenKey, PersistentDataType.STRING);
    }

    /** Ghi mã vào rương; rương đã có mã (người khác cũng liên kết) thì dùng lại. */
    private String tag(Block block) {
        Container snapshot = (Container) block.getState();
        String token = token(snapshot);
        if (token == null) {
            token = UUID.randomUUID().toString();
            snapshot.getPersistentDataContainer().set(tokenKey, PersistentDataType.STRING, token);
            snapshot.update();
        }
        return token;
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
        // Sao chép vì liên kết hỏng bị gỡ ngay trong lúc duyệt
        for (Spot spot : List.copyOf(links.getOrDefault(player.getUniqueId(), Map.of()).keySet())) {
            Container container = loaded(player, spot);
            if (container != null && near(container.getBlock(), build) && canOpen(player, container.getBlock())) {
                result.add(container.getLocation());
            }
        }
        return result;
    }

    /** Đọc kho đồ ngay lúc này; không được giữ lại qua tick khác. */
    List<Inventory> inventories(Player player, List<Location> allowed) {
        List<Inventory> result = new ArrayList<>();
        Set<Location> seen = new HashSet<>();
        for (Location location : allowed) {
            Container container = player.getWorld().equals(location.getWorld())
                    ? loaded(player, Spot.of(location.getBlock())) : null;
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

    /**
     * Rương của một liên kết, null nếu chưa dùng được. Chunk đã nạp mà rương không còn hoặc mã
     * không khớp thì xóa liên kết.
     */
    private Container loaded(Player player, Spot spot) {
        World world = player.getWorld();
        String expected = links.getOrDefault(player.getUniqueId(), Map.of()).get(spot);
        Vec3i p = spot.position();
        if (expected == null || !world.getUID().equals(spot.world())
                || !world.isChunkLoaded(p.x() >> 4, p.z() >> 4)) {
            return null;
        }
        // false: không chụp bản sao toàn bộ dữ liệu rương
        if (world.getBlockAt(p.x(), p.y(), p.z()).getState(false) instanceof Container container
                && expected.equals(token(container))) {
            return container;
        }
        unlink(player.getUniqueId(), spot);
        return null;
    }

    boolean allowUnsupported() {
        return settings.get().allowUnsupported();
    }

    /**
     * Bộ đếm vật phẩm trong rương cho một lệnh: quyền mở rương chỉ hỏi một lần, dù đếm nhiều vật liệu.
     */
    public ToIntFunction<Material> counter(Player player) {
        List<Inventory> sources = usable(player);
        return material -> {
            int total = 0;
            for (Inventory inventory : sources) {
                total += countIn(inventory, material);
            }
            return total;
        };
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
