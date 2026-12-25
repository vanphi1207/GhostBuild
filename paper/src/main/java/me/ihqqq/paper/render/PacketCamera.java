package me.ihqqq.paper.render;

import java.util.function.ObjIntConsumer;
import org.bukkit.util.Vector;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.NamespacedKey;
import org.bukkit.Material;
import me.ihqqq.core.service.Aiming;
import io.github.retrooper.packetevents.util.SpigotConversionUtil;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSetSlot;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerHeldItemChange;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientHeldItemChange;
import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListener;
import com.github.retrooper.packetevents.event.PacketListenerCommon;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.DiggingAction;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerBlockPlacement;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerDigging;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientTeleportConfirm;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientUseItem;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerAcknowledgeBlockChanges;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerAbilities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerPositionAndLook;
import me.ihqqq.core.model.Vec3i;
import me.ihqqq.paper.Messages;
import me.ihqqq.paper.adapter.Scheduler;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Chỉ client "bay" lên, người chơi trên server đứng nguyên. Packet di chuyển và tương tác gửi về
 * bị chặn: di chuyển dùng để biết camera đang nhìn đâu, cú bấm thành chốt hoặc hủy.
 * Gói nhận chạy trên luồng mạng, nên trạng thái phải an toàn đa luồng.
 */
public final class PacketCamera implements AimCamera, PacketListener, Listener {

    private static final double LEASH = 48;
    private static final double EYE_HEIGHT = 1.62;
    private static final long COMBAT_MILLIS = 10_000;

    private record View(double x, double y, double z, float yaw, float pitch) {
    }

    private static final class Cam {
        private final Location vantage;
        private volatile View view;
        /** Trước khi client xác nhận, gói di chuyển vẫn là vị trí cũ. */
        private volatile boolean confirmed;
        private final Set<Integer> teleports = ConcurrentHashMap.newKeySet();
        /** Một cú bấm sinh nhiều gói (dùng rồi vung tay); chỉ lấy quyết định đầu tiên. */
        private final AtomicBoolean decided = new AtomicBoolean();
        /** Ô đồ đang chọn lúc bắt đầu; client luôn được đưa về ô này. */
        private int slot;
        private int refresh;

        private Cam(Location vantage) {
            this.vantage = vantage;
            this.view = new View(vantage.getX(), vantage.getY(), vantage.getZ(), vantage.getYaw(),
                    vantage.getPitch());
        }
    }

    private final Scheduler scheduler;
    private final Supplier<Messages> messages;
    private final Consumer<Player> lock;
    private final Consumer<Player> cancel;
    private final ObjIntConsumer<Player> rotate;
    private final Map<UUID, Cam> cams = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastHurt = new ConcurrentHashMap<>();
    /** Số âm để không trùng với teleport id của server. */
    private final AtomicInteger teleportIds = new AtomicInteger(-1000);
    private PacketListenerCommon registration;
    private boolean ending;

    public PacketCamera(Scheduler scheduler, Supplier<Messages> messages, Consumer<Player> lock,
                        Consumer<Player> cancel, ObjIntConsumer<Player> rotate) {
        this.rotate = rotate;
        this.scheduler = scheduler;
        this.messages = messages;
        this.lock = lock;
        this.cancel = cancel;
    }

    public void register() {
        registration = PacketEvents.getAPI().getEventManager().registerListener(this, PacketListenerPriority.LOW);
    }

    public void unregister() {
        if (registration != null) {
            PacketEvents.getAPI().getEventManager().unregisterListener(registration);
        }
    }

    @Override
    public boolean active(Player player) {
        return cams.containsKey(player.getUniqueId());
    }

    @Override
    public void start(Player player, Vec3i size) {
        if (active(player) || !player.hasPermission("ghostbuild.overview")
                || player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        boolean fighting = System.currentTimeMillis()
                - lastHurt.getOrDefault(player.getUniqueId(), 0L) < COMBAT_MILLIS;
        Location vantage = fighting || player.isInsideVehicle() || player.isGliding() || player.isDead()
                ? null : Overview.vantage(player, size);
        if (vantage == null) {
            messages.get().send(player, "overview-unavailable");
            return;
        }
        Cam cam = new Cam(vantage);
        cam.slot = player.getInventory().getHeldItemSlot();
        cams.put(player.getUniqueId(), cam);
        move(player, cam, vantage);
        hideHands(player);
        messages.get().send(player, "overview-packet");
    }

    /** Cho client bay và đặt nó ở điểm nhìn. */
    private void move(Player player, Cam cam, Location to) {
        cam.confirmed = false;
        send(player, new WrapperPlayServerPlayerAbilities(false, true, true,
                player.getGameMode() == GameMode.CREATIVE, 0.05f, 0.1f));
        int id = teleportIds.decrementAndGet();
        cam.teleports.add(id);
        cam.view = new View(to.getX(), to.getY(), to.getZ(), to.getYaw(), to.getPitch());
        send(player, new WrapperPlayServerPlayerPositionAndLook(new Vector3d(to.getX(), to.getY(), to.getZ()),
                to.getYaw(), to.getPitch(), (byte) 0, id, false));
    }

    /**
     * Chỉ client thấy: thanh đồ và tay phụ chứa vật phẩm có mô hình rỗng, nên không vẽ tay hay đồ.
     * Kho đồ thật trên server không đổi.
     */
    private static void hideHands(Player player) {
        org.bukkit.inventory.ItemStack blank = new org.bukkit.inventory.ItemStack(Material.PAPER);
        ItemMeta meta = blank.getItemMeta();
        meta.setItemModel(NamespacedKey.minecraft("air"));
        meta.setHideTooltip(true);
        blank.setItemMeta(meta);
        var item = SpigotConversionUtil.fromBukkitItemStack(blank);
        // Ô 36-44 là thanh đồ, 45 là tay phụ
        for (int slot = 36; slot <= 45; slot++) {
            send(player, new WrapperPlayServerSetSlot(0, 0, slot, item));
        }
    }

    private void zoom(Player player, Cam cam, boolean in) {
        if (!cam.confirmed) {
            return;
        }
        Location eye = eye(player);
        Vector direction = eye.getDirection();
        var hit = eye.getWorld().rayTraceBlocks(eye, direction, 128);
        double distance = hit == null ? 32 : hit.getHitPosition().distance(eye.toVector());
        double step = Aiming.zoomStep(distance, in);
        if (step == 0) {
            return;
        }
        Location to = eye.clone().subtract(0, EYE_HEIGHT, 0).add(direction.multiply(step));
        if (to.distanceSquared(cam.vantage) <= LEASH * LEASH
                && to.getWorld().isChunkLoaded(to.getBlockX() >> 4, to.getBlockZ() >> 4)
                && to.getBlock().isPassable() && to.clone().add(0, 1, 0).getBlock().isPassable()) {
            move(player, cam, to);
        }
    }

    private static void send(Player player, PacketWrapper<?> packet) {
        PacketEvents.getAPI().getPlayerManager().sendPacket(player, packet);
    }

    @Override
    public void leash(Player player) {
        Cam cam = cams.get(player.getUniqueId());
        if (cam == null) {
            return;
        }
        // Server có thể gửi lại kho đồ thật, nên thỉnh thoảng ẩn lại
        if (++cam.refresh % 10 == 0) {
            hideHands(player);
        }
        if (!cam.confirmed) {
            return;
        }
        View view = cam.view;
        double x = view.x() - cam.vantage.getX();
        double y = view.y() - cam.vantage.getY();
        double z = view.z() - cam.vantage.getZ();
        if (x * x + y * y + z * z > LEASH * LEASH) {
            move(player, cam, cam.vantage);
            messages.get().send(player, "overview-leash");
        }
    }

    @Override
    public Location eye(Player player) {
        Cam cam = cams.get(player.getUniqueId());
        if (cam == null) {
            return player.getEyeLocation();
        }
        View view = cam.view;
        return new Location(cam.vantage.getWorld(), view.x(), view.y() + EYE_HEIGHT, view.z(),
                view.yaw(), view.pitch());
    }

    @Override
    public void end(Player player) {
        if (!active(player)) {
            return;
        }
        // Dịch chuyển của server làm nó bỏ qua gói di chuyển cũ cho tới khi client xác nhận
        ending = true;
        try {
            player.teleport(player.getLocation());
        } finally {
            ending = false;
        }
        release(player);
    }

    /** Trả quyền điều khiển cho server, không dịch chuyển. */
    private void release(Player player) {
        if (cams.remove(player.getUniqueId()) == null) {
            return;
        }
        // Gửi lại quyền bay thật; server chưa hề đổi nó
        player.setAllowFlight(player.getAllowFlight());
        player.setFlying(player.isFlying());
        player.updateInventory();
    }

    @Override
    public void endAll() {
        for (UUID id : List.copyOf(cams.keySet())) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) {
                end(player);
            }
        }
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        UUID id = event.getUser().getUUID();
        Cam cam = id == null || cams.isEmpty() ? null : cams.get(id);
        if (cam == null) {
            return;
        }
        var type = event.getPacketType();
        if (type == PacketType.Play.Client.TELEPORT_CONFIRM) {
            if (cam.teleports.remove(new WrapperPlayClientTeleportConfirm(event).getTeleportId())) {
                event.setCancelled(true);
                cam.confirmed = true;
            }
        } else if (WrapperPlayClientPlayerFlying.isFlying(type)) {
            event.setCancelled(true);
            if (cam.confirmed) {
                update(cam, new WrapperPlayClientPlayerFlying(event));
            }
        } else if (type == PacketType.Play.Client.HELD_ITEM_CHANGE) {
            event.setCancelled(true);
            scroll(id, cam, new WrapperPlayClientHeldItemChange(event).getSlot());
            event.getUser().sendPacket(new WrapperPlayServerHeldItemChange(cam.slot));
        } else if (type == PacketType.Play.Client.CLICK_WINDOW
                || type == PacketType.Play.Client.CREATIVE_INVENTORY_ACTION
                || type == PacketType.Play.Client.PICK_ITEM_FROM_BLOCK
                || type == PacketType.Play.Client.PICK_ITEM_FROM_ENTITY) {
            // Client đang cầm đồ giả, không cho thao tác kho đồ
            event.setCancelled(true);
        } else if (type == PacketType.Play.Client.PLAYER_ABILITIES
                || type == PacketType.Play.Client.VEHICLE_MOVE
                || type == PacketType.Play.Client.INTERACT_ENTITY
                || type == PacketType.Play.Client.ATTACK) {
            event.setCancelled(true);
        } else if (type == PacketType.Play.Client.USE_ITEM) {
            event.setCancelled(true);
            acknowledge(event, new WrapperPlayClientUseItem(event).getSequence());
            decide(id, cam, lock);
        } else if (type == PacketType.Play.Client.PLAYER_BLOCK_PLACEMENT) {
            event.setCancelled(true);
            acknowledge(event, new WrapperPlayClientPlayerBlockPlacement(event).getSequence());
            decide(id, cam, lock);
        } else if (type == PacketType.Play.Client.PLAYER_DIGGING) {
            event.setCancelled(true);
            WrapperPlayClientPlayerDigging digging = new WrapperPlayClientPlayerDigging(event);
            acknowledge(event, digging.getSequence());
            DiggingAction action = digging.getAction();
            if (action == DiggingAction.SWAP_ITEM_WITH_OFFHAND) {
                decide(id, cam, lock);
            } else if (action == DiggingAction.START_DIGGING || action == DiggingAction.DROP_ITEM
                    || action == DiggingAction.DROP_ITEM_STACK) {
                decide(id, cam, cancel);
            }
        } else if (type == PacketType.Play.Client.ANIMATION || type == PacketType.Play.Client.PUNCH) {
            event.setCancelled(true);
            decide(id, cam, cancel);
        }
    }

    /** Lăn chuột: zoom; giữ Shift thì xoay công trình. */
    private void scroll(UUID id, Cam cam, int slot) {
        int delta = Math.floorMod(slot - cam.slot, 9);
        if (delta == 0) {
            return;
        }
        boolean up = delta > 4;
        scheduler.global(() -> {
            Player player = Bukkit.getPlayer(id);
            if (player == null || cams.get(id) != cam) {
                return;
            }
            if (player.isSneaking()) {
                rotate.accept(player, up ? 3 : 1);
            } else {
                zoom(player, cam, up);
            }
        });
    }

    private static void update(Cam cam, WrapperPlayClientPlayerFlying packet) {
        View old = cam.view;
        var location = packet.getLocation();
        boolean moved = packet.hasPositionChanged();
        boolean turned = packet.hasRotationChanged();
        cam.view = new View(moved ? location.getX() : old.x(), moved ? location.getY() : old.y(),
                moved ? location.getZ() : old.z(), turned ? location.getYaw() : old.yaw(),
                turned ? location.getPitch() : old.pitch());
    }

    /** Client đoán trước thay đổi block; báo đã xử lý để nó hoàn lại. */
    private static void acknowledge(PacketReceiveEvent event, int sequence) {
        event.getUser().sendPacket(new WrapperPlayServerAcknowledgeBlockChanges(sequence));
    }

    private void decide(UUID id, Cam cam, Consumer<Player> action) {
        if (!cam.decided.compareAndSet(false, true)) {
            return;
        }
        scheduler.global(() -> {
            Player player = Bukkit.getPlayer(id);
            if (player != null && cams.get(id) == cam) {
                action.accept(player);
                // Bị từ chối (vùng bảo vệ) thì vẫn đang ngắm, cho bấm tiếp
                cam.decided.set(false);
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player) {
            lastHurt.put(player.getUniqueId(), System.currentTimeMillis());
            if (active(player)) {
                // Người chơi không thấy quanh thân mình, trả góc nhìn ngay
                scheduler.global(() -> cancel.accept(player));
            }
        }
    }

    /** Plugin khác dịch chuyển: client theo server, chỉ cần dừng chặn. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        if (!ending && active(player)) {
            // Gỡ trước khi hủy ngắm để không dịch chuyển người chơi về chỗ cũ
            scheduler.global(() -> cancel.accept(player));
            release(player);
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        if (active(player)) {
            release(player);
            scheduler.global(() -> cancel.accept(player));
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        cams.remove(event.getPlayer().getUniqueId());
        lastHurt.remove(event.getPlayer().getUniqueId());
    }
}
