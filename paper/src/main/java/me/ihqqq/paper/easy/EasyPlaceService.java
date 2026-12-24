package me.ihqqq.paper.easy;

import me.ihqqq.core.config.EasyPlaceSettings;
import me.ihqqq.core.model.BlockState;
import me.ihqqq.core.model.Placement;
import me.ihqqq.core.model.Vec3i;
import me.ihqqq.core.service.MaterialUnits;
import me.ihqqq.core.service.PlaceRules;
import me.ihqqq.paper.Messages;
import me.ihqqq.paper.render.PlacementController;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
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

    public EasyPlaceService(PlacementController placements, ChestLinks chests, FloatingBlocks floating, Supplier<Messages> messages,
                            Supplier<EasyPlaceSettings> settings) {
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
        var build = placements.build(id).orElse(null);
        if (build == null || !build.world().equals(player.getWorld().getUID())) {
            return;
        }
        Vec3i cell = aimedCell(player, build);
        if (cell == null) {
            return;
        }
        // Chặn cả tay phụ, nếu không vật đang cầm sẽ được đặt vào ô
        event.setCancelled(true);
        int now = Bukkit.getCurrentTick();
        if (event.getHand() != EquipmentSlot.HAND || now - lastUse.getOrDefault(id, -100) < COOLDOWN_TICKS) {
            return;
        }
        lastUse.put(id, now);
        place(player, build, cell);
    }

    /** Ô đầu tiên trên đường ngắm còn trống và thuộc tầng đang xem. */
    private Vec3i aimedCell(Player player, PlacementController.Build build) {
        var eye = player.getEyeLocation();
        Vector step = eye.getDirection().multiply(0.1);
        for (double travelled = 0; travelled < REACH; travelled += 0.1) {
            eye.add(step);
            Block block = eye.getBlock();
            Vec3i cell = new Vec3i(block.getX(), block.getY(), block.getZ());
            BlockState target = target(build, cell);
            boolean shown = build.layer() == Placement.ALL_LAYERS
                    || cell.y() - build.origin().y() == build.layer();
            if (target != null && shown && block.isReplaceable()) {
                return cell;
            }
            if (block.getType().isOccluding()) {
                return null;
            }
        }
        return null;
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
        chests.forget(id);
    }
}
