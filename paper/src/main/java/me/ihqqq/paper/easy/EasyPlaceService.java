package me.ihqqq.paper.easy;

import me.ihqqq.core.config.EasyPlaceSettings;
import me.ihqqq.core.model.BlockState;
import me.ihqqq.core.model.Placement;
import me.ihqqq.core.model.Vec3i;
import me.ihqqq.core.service.MaterialUnits;
import me.ihqqq.core.service.PlaceRules;
import me.ihqqq.paper.Messages;
import me.ihqqq.paper.render.PlacementController;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/** Bấm chuột phải vào ô hình chiếu để đặt đúng block, lấy vật phẩm từ túi rồi tới rương liên kết. */
public final class EasyPlaceService implements Listener {

    private static final double REACH = 5;
    private static final int COOLDOWN_TICKS = 4;

    private final PlacementController placements;
    private final ChestLinks chests;
    private final FloatingBlocks floating;
    private final Supplier<Messages> messages;
    private final Supplier<EasyPlaceSettings> settings;
    private final Set<UUID> enabled = new HashSet<>();
    private final Map<UUID, Integer> lastUse = new HashMap<>();

    private final Plugin plugin;
    /** Hộp bấm vô hình ở ô đang ngắm, chỉ dùng khi tay không (client không gửi cú bấm vào không khí). */
    private final Map<UUID, Interaction> hitboxes = new HashMap<>();
    private final Map<UUID, Integer> hitboxPausedUntil = new HashMap<>();

    public EasyPlaceService(Plugin plugin, PlacementController placements, ChestLinks chests, FloatingBlocks floating, Supplier<Messages> messages,
                            Supplier<EasyPlaceSettings> settings) {
        this.plugin = plugin;
        this.placements = placements;
        this.chests = chests;
        this.floating = floating;
        this.messages = messages;
        this.settings = settings;
    }

    public void toggle(Player player) {
        if (!settings.get().enabled()) {
            messages.get().send(player, "feature-disabled");
        } else if (enabled.remove(player.getUniqueId())) {
            removeHitbox(player.getUniqueId());
            messages.get().send(player, "easy-off");
        } else {
            enabled.add(player.getUniqueId());
            messages.get().send(player, "easy-on");
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        if (chests.probing() || !event.getAction().isRightClick() || !enabled.contains(id)
                || !settings.get().enabled() || !player.hasPermission("ghostbuild.easyplace")
                || player.getGameMode() == GameMode.SPECTATOR || player.getGameMode() == GameMode.ADVENTURE) {
            return;
        }
        // Plugin khác đã chặn cú bấm vào block thì không làm gì thêm
        if (event.getAction() == Action.RIGHT_CLICK_BLOCK
                && event.useItemInHand() == org.bukkit.event.Event.Result.DENY) {
            return;
        }
        var build = currentBuild(player);
        if (build == null) {
            return;
        }
        Vec3i cell = aimedCell(player, build);
        if (cell == null) {
            return;
        }
        // Chặn cả tay phụ, nếu không vật đang cầm sẽ được đặt vào ô
        event.setCancelled(true);
        if (event.getHand() == EquipmentSlot.HAND) {
            use(player, build, cell);
        }
    }

    /** Bấm chuột phải vào hộp bấm (tay không). */
    @EventHandler
    public void onHitboxUse(PlayerInteractEntityEvent event) {
        Player player = event.getPlayer();
        Interaction hitbox = hitboxes.get(player.getUniqueId());
        if (hitbox == null || !hitbox.equals(event.getRightClicked())) {
            return;
        }
        event.setCancelled(true);
        var build = currentBuild(player);
        if (event.getHand() != EquipmentSlot.HAND || build == null) {
            return;
        }
        Vec3i cell = aimedCell(player, build);
        if (cell != null) {
            use(player, build, cell);
        }
    }

    /** Đánh vào hộp bấm: gỡ nó một lúc để người chơi phá được block phía sau. */
    @EventHandler
    public void onHitboxAttack(PrePlayerAttackEntityEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        Interaction hitbox = hitboxes.get(id);
        if (hitbox != null && hitbox.equals(event.getAttacked())) {
            event.setCancelled(true);
            removeHitbox(id);
            hitboxPausedUntil.put(id, Bukkit.getCurrentTick() + 40);
        }
    }

    private void use(Player player, PlacementController.Build build, Vec3i cell) {
        int now = Bukkit.getCurrentTick();
        if (now - lastUse.getOrDefault(player.getUniqueId(), -100) < COOLDOWN_TICKS) {
            return;
        }
        lastUse.put(player.getUniqueId(), now);
        place(player, build, cell);
    }

    private PlacementController.Build currentBuild(Player player) {
        var build = placements.build(player.getUniqueId()).orElse(null);
        return build != null && build.world().equals(player.getWorld().getUID()) ? build : null;
    }

    /** Mỗi 2 tick: dời hộp bấm theo ô người chơi đang ngắm. */
    public void tick() {
        if (Bukkit.getCurrentTick() % 2 != 0) {
            return;
        }
        for (UUID id : enabled) {
            Player player = Bukkit.getPlayer(id);
            Vec3i cell = player == null ? null : hitboxCell(player);
            if (cell == null) {
                removeHitbox(id);
                continue;
            }
            Location at = new Location(player.getWorld(), cell.x() + 0.5, cell.y(), cell.z() + 0.5);
            Interaction hitbox = hitboxes.get(id);
            if (hitbox != null && hitbox.isValid() && hitbox.getWorld().equals(at.getWorld())) {
                if (hitbox.getLocation().distanceSquared(at) > 0.01) {
                    hitbox.teleport(at);
                }
                continue;
            }
            removeHitbox(id);
            hitbox = player.getWorld().spawn(at, Interaction.class, entity -> {
                entity.setVisibleByDefault(false);
                entity.setPersistent(false);
                entity.setInteractionWidth(1);
                entity.setInteractionHeight(1);
                entity.setResponsive(true);
            });
            player.showEntity(plugin, hitbox);
            hitboxes.put(id, hitbox);
        }
    }

    private Vec3i hitboxCell(Player player) {
        if (!settings.get().enabled() || !player.hasPermission("ghostbuild.easyplace")
                || player.getGameMode() == GameMode.SPECTATOR || player.getGameMode() == GameMode.ADVENTURE
                || !player.getInventory().getItemInMainHand().getType().isAir()
                || Bukkit.getCurrentTick() < hitboxPausedUntil.getOrDefault(player.getUniqueId(), 0)) {
            return null;
        }
        var build = currentBuild(player);
        return build == null ? null : aimedCell(player, build);
    }

    private void removeHitbox(UUID id) {
        Interaction hitbox = hitboxes.remove(id);
        if (hitbox != null) {
            hitbox.remove();
        }
    }

    public void shutdown() {
        hitboxes.values().forEach(Interaction::remove);
        hitboxes.clear();
    }

    /**
     * Ô hình chiếu còn trống đang được ngắm. Ưu tiên ô có block thu nhỏ nằm ngay tâm ngắm,
     * không trúng block nhỏ nào thì lấy lớp kính gần nhất.
     */
    private Vec3i aimedCell(Player player, PlacementController.Build build) {
        var eye = player.getEyeLocation();
        Vector origin = eye.toVector();
        Vector direction = eye.getDirection();
        Vector step = direction.clone().multiply(0.05);
        Block head = eye.getBlock();
        Vec3i nearest = null;
        for (double travelled = 0; travelled < REACH; travelled += 0.05) {
            eye.add(step);
            Block block = eye.getBlock();
            Vec3i cell = new Vec3i(block.getX(), block.getY(), block.getZ());
            boolean shown = build.layer() == Placement.ALL_LAYERS
                    || cell.y() - build.origin().y() == build.layer();
            // Bỏ qua ô chứa đầu người chơi, nếu không tâm ngắm luôn trúng nó trước
            if (shown && block.isReplaceable() && target(build, cell) != null
                    && !block.equals(head)) {
                BoundingBox core = new BoundingBox(cell.x() + 0.25, cell.y() + 0.25, cell.z() + 0.25,
                        cell.x() + 0.75, cell.y() + 0.75, cell.z() + 0.75);
                if (core.rayTrace(origin, direction, REACH) != null) {
                    return cell;
                }
                if (nearest == null) {
                    nearest = cell;
                }
            }
            if (block.getType().isOccluding()) {
                break;
            }
        }
        return nearest;
    }

    /** Block mong muốn tại vị trí trong thế giới, null nếu ngoài công trình hoặc là không khí. */
    private static BlockState target(PlacementController.Build build, Vec3i p) {
        Vec3i o = build.origin();
        Vec3i size = build.view().size();
        int x = p.x() - o.x();
        int y = p.y() - o.y();
        int z = p.z() - o.z();
        if (x < 0 || y < 0 || z < 0 || x >= size.x() || y >= size.y() || z >= size.z()) {
            return null;
        }
        BlockState state = build.view().get(x, y, z);
        return state.isAir() ? null : state;
    }

    private record Part(Block block, BlockData data) {
    }

    private void place(Player player, PlacementController.Build build, Vec3i cell) {
        Vec3i move = PlaceRules.toPrimary(target(build, cell));
        Vec3i primary = new Vec3i(cell.x() + move.x(), cell.y() + move.y(), cell.z() + move.z());
        BlockState wanted = target(build, primary);
        BlockState clean = wanted == null ? null : PlaceRules.placeable(wanted).orElse(null);
        if (clean == null) {
            tell(player, "easy-manual");
            return;
        }
        List<BlockState> states = new ArrayList<>(List.of(clean));
        List<Vec3i> positions = new ArrayList<>(List.of(primary));
        var second = PlaceRules.secondary(wanted);
        if (second.isPresent()) {
            Vec3i offset = second.get();
            Vec3i other = new Vec3i(primary.x() + offset.x(), primary.y() + offset.y(), primary.z() + offset.z());
            BlockState otherState = target(build, other);
            BlockState otherClean = otherState == null ? null : PlaceRules.placeable(otherState).orElse(null);
            if (otherClean == null) {
                tell(player, "easy-manual");
                return;
            }
            states.add(otherClean);
            positions.add(other);
        }
        World world = player.getWorld();
        List<Part> parts = new ArrayList<>();
        for (int i = 0; i < states.size(); i++) {
            Vec3i p = positions.get(i);
            if (p.y() < world.getMinHeight() || p.y() >= world.getMaxHeight()) {
                return;
            }
            Block block = world.getBlockAt(p.x(), p.y(), p.z());
            if (!block.isReplaceable() || !world.getWorldBorder().isInside(block.getLocation())) {
                tell(player, "easy-blocked");
                return;
            }
            BlockData data;
            try {
                data = Bukkit.createBlockData(states.get(i).asString());
            } catch (IllegalArgumentException e) {
                tell(player, "easy-manual");
                return;
            }
            if (data.getMaterial().isSolid() && !world.getNearbyEntities(BoundingBox.of(block),
                    entity -> entity instanceof LivingEntity).isEmpty()) {
                tell(player, "easy-blocked");
                return;
            }
            parts.add(new Part(block, data));
        }
        Part first = parts.get(0);
        boolean unsupported = !FloatingBlocks.supported(first.block(), first.data());
        if (unsupported && !settings.get().allowUnsupported()) {
            tell(player, "easy-support");
            return;
        }
        Material item = first.data().getPlacementMaterial();
        int units = MaterialUnits.of(wanted);
        if (item.isAir() || !item.isItem() || units <= 0) {
            tell(player, "easy-manual");
            return;
        }
        boolean free = player.getGameMode() == GameMode.CREATIVE;
        List<Inventory> sources = new ArrayList<>();
        if (!free) {
            sources.add(player.getInventory());
            sources.addAll(chests.usable(player));
            if (available(sources, item) < units) {
                player.sendActionBar(messages.get().component("easy-missing", "count", Integer.toString(units))
                        .append(Component.space()).append(Component.translatable(item.translationKey())));
                return;
            }
        }
        if (!apply(player, parts, item, unsupported)) {
            tell(player, "easy-denied");
            return;
        }
        if (!free) {
            take(sources, item, units);
        }
        player.swingMainHand();
        world.playSound(first.block().getLocation(), first.data().getSoundGroup().getPlaceSound(), 1, 1);
    }

    /** Đặt rồi phát BlockPlaceEvent để plugin bảo vệ và ghi log xử lý; bị hủy thì trả lại như cũ. */
    private boolean apply(Player player, List<Part> parts, Material item, boolean unsupported) {
        List<org.bukkit.block.BlockState> before = parts.stream().map(part -> part.block().getState()).toList();
        // Đăng ký giữ trước khi đặt, để không rơi ngay trong lúc đặt
        if (unsupported) {
            parts.forEach(part -> floating.hold(part.block(), part.data().getMaterial()));
        }
        for (int i = 0; i < parts.size(); i++) {
            // Chỉ cập nhật vật lý khi đặt ô cuối, để nửa dưới cửa không tự vỡ
            parts.get(i).block().setBlockData(parts.get(i).data(), !unsupported && i == parts.size() - 1);
        }
        boolean allowed = true;
        for (int i = 0; i < parts.size() && allowed; i++) {
            Block block = parts.get(i).block();
            BlockPlaceEvent event = new BlockPlaceEvent(block, before.get(i),
                    block.getRelative(org.bukkit.block.BlockFace.DOWN), new ItemStack(item), player, true,
                    EquipmentSlot.HAND);
            Bukkit.getPluginManager().callEvent(event);
            allowed = !event.isCancelled() && event.canBuild();
        }
        if (!allowed) {
            parts.forEach(part -> floating.release(part.block()));
            before.forEach(state -> state.update(true, false));
            return false;
        }
        // BlockPlaceEvent ở trên đã xóa đánh dấu (FloatingBlocks.onPlace) nên ghi lại
        if (unsupported) {
            parts.forEach(part -> floating.hold(part.block(), part.data().getMaterial()));
        }
        return true;
    }

    private static int available(List<Inventory> sources, Material item) {
        int total = 0;
        for (Inventory inventory : sources) {
            total += ChestLinks.countIn(inventory, item);
        }
        return total;
    }

    private static void take(List<Inventory> sources, Material item, int units) {
        for (Inventory inventory : sources) {
            ItemStack[] contents = inventory.getStorageContents();
            for (int i = 0; i < contents.length && units > 0; i++) {
                if (ChestLinks.plain(contents[i], item)) {
                    int used = Math.min(units, contents[i].getAmount());
                    ItemStack rest = contents[i].clone();
                    rest.setAmount(rest.getAmount() - used);
                    inventory.setItem(i, rest.getAmount() == 0 ? null : rest);
                    units -= used;
                }
            }
        }
    }

    private void tell(Player player, String key) {
        player.sendActionBar(messages.get().component(key));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        enabled.remove(id);
        lastUse.remove(id);
        hitboxPausedUntil.remove(id);
        removeHitbox(id);
        chests.forget(id);
    }
}
