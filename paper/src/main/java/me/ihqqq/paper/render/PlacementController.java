package me.ihqqq.paper.render;

import org.bukkit.util.RayTraceResult;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.block.Action;
import me.ihqqq.core.service.Aiming;
import me.ihqqq.core.service.BoxMesher;
import me.ihqqq.core.service.Cooldown;
import me.ihqqq.core.config.OwnershipSettings;
import me.ihqqq.core.config.AimSettings;
import me.ihqqq.core.config.ProgressSettings;
import me.ihqqq.core.config.RenderSettings;
import me.ihqqq.core.model.BlockState;
import me.ihqqq.core.model.Blueprint;
import me.ihqqq.core.model.BlueprintInfo;
import me.ihqqq.core.model.Box;
import me.ihqqq.core.model.Placement;
import me.ihqqq.core.model.UsagePolicy;
import me.ihqqq.core.port.OwnershipStore;
import me.ihqqq.core.port.SessionStore;
import me.ihqqq.core.service.ResumeRules;
import me.ihqqq.core.service.AccessService;
import me.ihqqq.core.model.Vec3i;
import me.ihqqq.core.port.BlueprintRepository;
import me.ihqqq.core.service.BlueprintCache;
import me.ihqqq.core.service.HologramEngine;
import me.ihqqq.core.service.HologramPlanner;
import me.ihqqq.core.service.ImportService;
import me.ihqqq.core.service.Throttle;
import me.ihqqq.core.transform.Mirror;
import me.ihqqq.core.transform.Rotation;
import me.ihqqq.core.transform.Transform;
import me.ihqqq.paper.Messages;
import me.ihqqq.paper.adapter.Scheduler;
import me.ihqqq.paper.progress.ProgressService;
import me.ihqqq.paper.protect.ProtectionGuard;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Quản lý hình chiếu của người chơi. Mọi phương thức chạy trên luồng chính. */
public final class PlacementController implements Listener {

    private static final int REPLAN_DISTANCE = 4;
    private static final Set<String> HINT_KEYS = Set.of("facing", "half", "axis", "rotation", "face", "type", "hinge");

    private static final class Session {
        private Placement placement;
        private final Blueprint source;
        private Blueprint view;
        private int viewRevision;
        private boolean transforming;
        private Set<BlockState> occluding;
        private Vec3i plannedAt;
        private boolean dirty = true;
        private boolean planning;
        private int revision;
        private Map<Vec3i, BlockState> targets = Map.of();
        private Component notice;
        private boolean limited;
        private boolean preview;
        private boolean confirming;
        private boolean viaPermission;
        private boolean aiming;
        /** Vị trí cũ khi ngắm lại, để hủy thì quay về. */
        private Placement previous;
        private AimOutline outline;
        /** Hình dạng đã gộp, theo tọa độ bản gốc; null khi chưa tính hoặc đang tắt. */
        private List<Box> boxes;
        private boolean meshing;
        private long lockedTick = -10;
        private long droppedTick = -10;
        private long lastActive = System.nanoTime();

        private Session(Placement placement, Blueprint source) {
            this.placement = placement;
            this.source = source;
        }
    }

    private final Scheduler scheduler;
    private final BlueprintRepository repository;
    private final Supplier<BlueprintCache> cache;
    private final Supplier<ImportService> importer;
    private final Supplier<Messages> messages;
    private final Logger logger;
    private final BlockDisplayRenderer renderer;
    private final HologramEngine<BlockDisplayRenderer.Ghost> engine;
    private final Throttle throttle = new Throttle();
    private final Cooldown turnCooldown = new Cooldown(500, System::nanoTime);
    private final ProgressService progress;
    private final ProtectionGuard protection;
    private final Map<UUID, Session> sessions = new HashMap<>();
    private final Map<UUID, String> loading = new HashMap<>();
    private final OwnershipStore store;
    private final SessionStore suspended;
    /** 0 là thoát ra thì xóa luôn. */
    private int keepMinutes;
    private final Executor db;
    private final AccessService access;
    private final Supplier<OwnershipSettings> ownershipSettings;
    private RenderSettings settings;
    private AimSettings aimSettings = new AimSettings(false, 300, true, AimSettings.Camera.OFF);
    private AimCamera overview;
    private long ticks;

    public PlacementController(Scheduler scheduler, BlueprintRepository repository, Supplier<BlueprintCache> cache,
                               Supplier<ImportService> importer, Supplier<Messages> messages, Logger logger,
                               BlockDisplayRenderer renderer, RenderSettings settings,
                               OwnershipStore store, Executor db,
                               Supplier<OwnershipSettings> ownershipSettings,
                               ProgressSettings progressSettings, ProtectionGuard protection,
                               SessionStore suspended) {
        this.suspended = suspended;
        this.protection = protection;
        this.store = store;
        this.access = new AccessService(store);
        this.ownershipSettings = ownershipSettings;
        this.db = db;
        this.scheduler = scheduler;
        this.repository = repository;
        this.cache = cache;
        this.importer = importer;
        this.messages = messages;
        this.logger = logger;
        this.renderer = renderer;
        this.settings = settings;
        this.engine = new HologramEngine<>(renderer, settings.perBlock(2), System::nanoTime);
        this.progress = new ProgressService(scheduler, renderer, messages, engine::invalidate, progressSettings);
    }

    public void configure(RenderSettings value) {
        settings = value;
        engine.configure(value.perBlock(2));
        sessions.values().forEach(s -> s.dirty = true);
    }

    public ProgressService progress() {
        return progress;
    }

    public void configureProgress(ProgressSettings value) {
        progress.configure(value);
    }

    public void configureOffline(int minutes) {
        keepMinutes = Math.max(0, minutes);
    }

    public void configureAim(AimSettings value) {
        aimSettings = value;
        sessions.values().forEach(s -> s.boxes = null);
        sessions.values().stream().filter(s -> s.aiming).forEach(this::mesh);
    }

    public void tick() {
        Throttle.State state = throttle.update(Bukkit.getAverageTickTime(), settings.throttle(),
                settings.slowMspt(), settings.pauseMspt(), settings.resumeMspt());
        if (++ticks % settings.updateInterval() == 0) {
            List.copyOf(sessions.keySet()).forEach(this::update);
        }
        sessions.forEach((id, s) -> {
            if (s.aiming) {
                progress.remove(id);
            } else if (s.view != null) {
                progress.sync(id, s.placement.blueprintId(), s.view, s.placement.world(), s.placement.origin(),
                        s.preview);
            }
        });
        progress.tick();
        engine.tick(state);
        // Giải phóng schematic không còn dùng kể cả khi không ai đụng tới cache (P9)
        if (ticks % 1200 == 0) {
            cache.get().evictExpired();
        }
        // Mỗi 10 phút xóa hẳn những hình chiếu cất quá hạn
        if (ticks % 12_000 == 1) {
            long before = System.currentTimeMillis() - keepMinutes * 60_000L;
            write("xóa hình chiếu quá hạn", () -> suspended.purge(before));
        }
        if (ticks % 2 == 0) {
            sessions.forEach((id, s) -> {
                if (s.aiming) {
                    aim(id, s);
                }
            });
        }
        if (ticks % 5 == 0) {
            sessions.forEach(this::hint);
        }
    }

    private void update(UUID id) {
        Session s = sessions.get(id);
        Player player = Bukkit.getPlayer(id);
        if (player == null) {
            drop(id);
            return;
        }
        if (System.nanoTime() - s.lastActive > settings.idleTimeoutMinutes() * 60_000_000_000L) {
            drop(id);
            messages.get().send(player, "idle-removed");
            return;
        }
        if (s.viaPermission && !player.hasPermission("ghostbuild.blueprint." + s.placement.blueprintId())) {
            drop(id);
            messages.get().send(player, "not-owned");
            return;
        }
        if (!player.getWorld().getUID().equals(s.placement.world())) {
            engine.hide(id);
            s.plannedAt = null;
            return;
        }
        if (s.aiming || s.view == null) {
            return;
        }
        Vec3i at = position(player.getLocation().getBlock());
        boolean moved = s.plannedAt == null || distanceSquared(at, s.plannedAt) >= REPLAN_DISTANCE * REPLAN_DISTANCE;
        if (moved) {
            s.lastActive = System.nanoTime();
        }
        if (s.planning || !(moved || s.dirty)) {
            return;
        }
        s.planning = true;
        s.dirty = false;
        s.plannedAt = at;
        int revision = s.revision;
        Blueprint view = s.view;
        Placement placement = s.placement;
        Set<BlockState> occluding = s.occluding;
        int radius = settings.radius();
        scheduler.async(() -> {
            LinkedHashMap<Vec3i, BlockState> plan;
            Vec3i nearest;
            try {
                plan = HologramPlanner.plan(view, placement, at, radius, occluding::contains);
                nearest = plan.isEmpty() ? HologramPlanner.nearest(view, placement, at).orElse(null) : null;
            } catch (RuntimeException e) {
                logger.log(Level.SEVERE, "Lỗi khi tính hình chiếu " + placement.blueprintId(), e);
                scheduler.global(() -> s.planning = false);
                return;
            }
            scheduler.global(() -> {
                s.planning = false;
                // Bỏ kết quả cũ nếu hình chiếu đã bị đổi hoặc gỡ trong lúc tính
                Player online = Bukkit.getPlayer(id);
                if (sessions.get(id) == s && s.revision == revision && online != null
                        && online.getWorld().getUID().equals(placement.world())) {
                    engine.show(id, plan);
                    s.targets = plan;
                    s.notice = plan.isEmpty() ? emptyNotice(nearest, at) : null;
                } else {
                    s.dirty = true;
                }
            });
        });
    }

    private Component emptyNotice(Vec3i nearest, Vec3i at) {
        if (nearest == null) {
            return messages.get().component("empty-layer");
        }
        return messages.get().component("too-far",
                "pos", nearest.x() + " " + nearest.y() + " " + nearest.z(),
                "distance", Long.toString(Math.round(Math.sqrt(distanceSquared(nearest, at)))));
    }

    /** Thanh hành động: tên và hướng của block cần đặt tại ô đang ngắm. */
    private void hint(UUID id, Session s) {
        Player player = Bukkit.getPlayer(id);
        if (player == null || s.aiming || !player.getWorld().getUID().equals(s.placement.world())) {
            return;
        }
        if (s.preview) {
            player.sendActionBar(s.notice != null ? s.notice : messages.get().component("preview-hint"));
            return;
        }
        if (s.notice != null) {
            player.sendActionBar(s.notice);
            return;
        }
        Location eye = player.getEyeLocation();
        Vector step = eye.getDirection().multiply(0.1);
        for (int i = 0; i < 60; i++) {
            eye.add(step);
            Vec3i cell = new Vec3i(eye.getBlockX(), eye.getBlockY(), eye.getBlockZ());
            BlockState target = s.targets.get(cell);
            if (target != null && renderer.needed(id, cell, target)) {
                String details = target.properties().entrySet().stream()
                        .filter(e -> HINT_KEYS.contains(e.getKey()))
                        .map(e -> e.getKey() + "=" + e.getValue())
                        .collect(Collectors.joining(", "));
                Component name = Component.translatable(renderer.data(target).getMaterial().translationKey());
                player.sendActionBar(details.isEmpty() ? name : name.append(Component.text(" (" + details + ")")));
                return;
            }
            // Dừng ở block đặc thật để không chỉ xuyên tường
            if (eye.getBlock().getType().isOccluding()) {
                return;
            }
        }
    }

    private record Lookup(Optional<AccessService.Access> access, Optional<Placement> site) {
    }

    /** @param resume hiện lại hình chiếu đã cất, không bắt ngắm lại */
    private record Start(Placement placement, boolean limited, boolean preview, boolean viaPermission,
                         boolean resume) {
    }

    /** @param fresh bỏ vị trí đã xác nhận và xem trước chỗ mới */
    public void place(Player player, String blueprintId, boolean fresh) {
        UUID id = player.getUniqueId();
        BlueprintInfo info = repository.find(blueprintId).orElse(null);
        if (info == null) {
            messages.get().send(player, "not-found", "id", blueprintId);
            return;
        }
        if (full(id)) {
            messages.get().send(player, "server-busy");
            return;
        }
        if (loading.putIfAbsent(id, blueprintId) != null) {
            return;
        }
        // Admin không cần quyền riêng, tránh việc op bị tính lượt theo permission
        boolean permitted = !player.hasPermission("ghostbuild.admin") && player.hasPermission(info.permission());
        UsagePolicy policy = info.usage(ownershipSettings.get().usage());
        CompletableFuture.supplyAsync(() -> new Lookup(access.resolve(id, blueprintId, permitted, policy),
                        store.site(id, blueprintId)), db)
                .whenComplete((lookup, error) -> scheduler.global(() -> {
                    if (error != null) {
                        loading.remove(id);
                        logger.log(Level.SEVERE, "Không kiểm tra được quyền sở hữu", error);
                        send(id, "database-error");
                    } else {
                        decide(id, info, lookup, fresh);
                    }
                }));
    }

    private void decide(UUID id, BlueprintInfo info, Lookup lookup, boolean fresh) {
        Player player = Bukkit.getPlayer(id);
        if (player == null || !info.id().equals(loading.get(id))) {
            loading.remove(id);
            return;
        }
        AccessService.Access granted = lookup.access().orElse(null);
        boolean admin = player.hasPermission("ghostbuild.admin");
        String refusal = null;
        Start start = null;
        Placement here = new Placement(info.id(), player.getWorld().getUID(), target(player),
                Mirror.NONE, Rotation.NONE, 0);
        if (granted != null && granted.remaining() < 0) {
            start = new Start(here, false, false, granted.viaPermission(), false);
        } else if (granted != null && !fresh && lookup.site().isPresent()) {
            start = new Start(lookup.site().get(), true, false, granted.viaPermission(), false);
        } else if (granted != null && granted.remaining() > 0) {
            start = new Start(here.withLayer(Placement.ALL_LAYERS), true, true, granted.viaPermission(),
                    false);
        } else if (admin) {
            start = new Start(here, false, false, false, false);
        } else {
            refusal = granted == null ? "not-owned" : "no-uses";
        }
        if (start == null) {
            loading.remove(id);
            messages.get().send(player, refusal);
            return;
        }
        load(id, info, start);
    }

    private void load(UUID id, BlueprintInfo info, Start start) {
        Blueprint cached = cache.get().get(info.id()).orElse(null);
        if (cached != null) {
            start(id, start, cached);
            return;
        }
        ImportService service = importer.get();
        send(id, "loading", "file", info.fileName());
        scheduler.async(() -> {
            try {
                Blueprint blueprint = service.load(service.preflight(info.fileName()));
                cache.get().put(info.id(), blueprint);
                scheduler.global(() -> start(id, start, blueprint));
            } catch (Exception e) {
                logger.log(Level.WARNING, "Không nạp được " + info.id(), e);
                scheduler.global(() -> {
                    loading.remove(id);
                    send(id, "load-failed", "reason", String.valueOf(e.getMessage()));
                });
            }
        });
    }

    private void send(UUID id, String key, String... pairs) {
        Player player = Bukkit.getPlayer(id);
        if (player != null) {
            messages.get().send(player, key, pairs);
        }
    }

    private boolean full(UUID id) {
        return throttle.state() == Throttle.State.PAUSED
                || (!sessions.containsKey(id) && sessions.size() + loading.size() >= settings.maxActivePlacements());
    }

    private void start(UUID id, Start start, Blueprint source) {
        // Quyền có thể đã bị chuyển đi trong lúc nạp
        if (!start.placement().blueprintId().equals(loading.remove(id))) {
            return;
        }
        Player player = Bukkit.getPlayer(id);
        if (player == null) {
            return;
        }
        // Vị trí đã chốt từ trước vẫn phải kiểm tra lại, vùng bảo vệ có thể đã đổi
        boolean restored = start.resume() || (start.limited() && !start.preview());
        if (restored && !allowed(player, start.placement(), source)) {
            return;
        }
        drop(id);
        // Đã có hình chiếu đang dùng thì bản cất không còn giá trị
        write("bỏ hình chiếu đã cất", () -> suspended.discard(id));
        Session session = new Session(start.placement(), source);
        session.limited = start.limited();
        session.preview = start.preview();
        session.viaPermission = start.viaPermission();
        renderer.preview(id, start.preview());
        sessions.put(id, session);
        // Vị trí đã chốt từ trước thì hiện luôn, còn lại cho người chơi ngắm
        // Đang ngắm thì chưa cần xoay, lúc chốt mới tính
        if (restored) {
            transform(id, session);
            if (start.resume() && !start.preview()) {
                messages.get().send(player, "resumed", "id", session.placement.blueprintId());
            } else {
                announce(player, session);
            }
        } else {
            startAiming(player, session);
        }
    }

    private void announce(Player player, Session s) {
        messages.get().send(player, s.preview ? "preview" : "placed",
                "id", s.placement.blueprintId(), "layers", Integer.toString(s.source.size().y()));
    }

    public void overview(AimCamera value) {
        overview = value;
    }

    /** Hủy chế độ ngắm, ví dụ khi người chơi bị tấn công lúc đang nhìn từ trên cao. */
    public void abortAim(Player player) {
        Session s = aiming(player);
        if (s != null) {
            cancelAim(player, s);
        }
    }

    private void endOverview(UUID id) {
        Player player = Bukkit.getPlayer(id);
        if (overview != null && player != null) {
            overview.end(player);
        }
    }

    private void startAiming(Player player, Session s) {
        s.aiming = true;
        s.outline = renderer.outline();
        mesh(s);
        engine.hide(player.getUniqueId());
        changed(s);
        messages.get().send(player, "aim-started");
        if (overview != null) {
            overview.start(player, new Transform(s.placement.mirror(), s.placement.rotation())
                    .size(s.source.size()));
        }
        aim(player.getUniqueId(), s);
    }

    /** Gộp block thành hộp một lần cho mỗi hình chiếu, ngoài luồng chính. Trong lúc chờ vẫn hiện khung. */
    private void mesh(Session s) {
        if (!aimSettings.shape() || s.boxes != null || s.meshing) {
            return;
        }
        s.meshing = true;
        Blueprint source = s.source;
        int limit = aimSettings.maxBoxes();
        scheduler.async(() -> {
            List<Box> boxes = BoxMesher.mesh(source, limit);
            scheduler.global(() -> {
                s.boxes = boxes;
                s.meshing = false;
            });
        });
    }

    /** Dời khung theo hướng nhìn. */
    private void aim(UUID id, Session s) {
        Player player = Bukkit.getPlayer(id);
        if (player == null) {
            return;
        }
        Transform transform = new Transform(s.placement.mirror(), s.placement.rotation());
        Vec3i size = transform.size(s.source.size());
        Vec3i origin = s.placement.origin();
        if (overview != null) {
            overview.leash(player);
        }
        Location eye = overview != null ? overview.eye(player) : player.getEyeLocation();
        double range = overview != null && overview.active(player) ? 128 : 64;
        RayTraceResult hit = eye.getWorld().rayTraceBlocks(eye, eye.getDirection(), range);
        if (hit != null && hit.getHitBlock() != null && hit.getHitBlockFace() != null) {
            Block block = hit.getHitBlock();
            Block cell = block.isReplaceable() ? block : block.getRelative(hit.getHitBlockFace());
            origin = Aiming.origin(position(cell), size, Aiming.facing(eye.getYaw()));
        }
        Placement next = new Placement(s.placement.blueprintId(), player.getWorld().getUID(), origin,
                s.placement.mirror(), s.placement.rotation(), s.placement.layer());
        if (!next.equals(s.placement)) {
            s.placement = next;
            s.lastActive = System.nanoTime();
        }
        Vec3i original = s.source.size();
        List<Box> shape = !aimSettings.shape() || s.boxes == null ? null
                : s.boxes.stream().map(box -> transform.box(box, original)).toList();
        s.outline.update(player, origin, size, transform.direction("north"), shape, aimSettings.glow());
        player.sendActionBar(messages.get().component("aim-bar",
                "size", size.x() + "x" + size.y() + "x" + size.z(),
                "pos", origin.x() + " " + origin.y() + " " + origin.z(),
                "angle", Integer.toString(s.placement.rotation().quarterTurns() * 90)));
    }

    /** false nếu vị trí bị bảo vệ; khi đó vẫn ở chế độ ngắm. */
    private boolean lockAim(Player player, Session s) {
        if (!allowed(player, s.placement, s.source)) {
            return false;
        }
        s.aiming = false;
        s.previous = null;
        s.lockedTick = ticks;
        s.outline.remove();
        endOverview(player.getUniqueId());
        s.plannedAt = null;
        transform(player.getUniqueId(), s);
        changed(s);
        announce(player, s);
        return true;
    }

    private boolean allowed(Player player, Placement placement, Blueprint source) {
        World world = Bukkit.getWorld(placement.world());
        Vec3i size = new Transform(placement.mirror(), placement.rotation()).size(source.size());
        boolean allowed = world != null && protection.allows(player, placement.blueprintId(), world,
                Box.of(placement.origin(), size));
        if (!allowed) {
            messages.get().send(player, "protected");
        }
        return allowed;
    }

    private void cancelAim(Player player, Session s) {
        if (s.previous == null) {
            drop(player.getUniqueId());
        } else {
            s.placement = s.previous;
            if (!lockAim(player, s)) {
                drop(player.getUniqueId());
            }
        }
        messages.get().send(player, "aim-cancelled");
    }

    private Session aiming(Player player) {
        Session s = sessions.get(player.getUniqueId());
        return s != null && s.aiming ? s : null;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        Session s = sessions.get(event.getPlayer().getUniqueId());
        if (s == null || event.getAction() == Action.PHYSICAL) {
            return;
        }
        // Chặn cả tay phụ của cú bấm vừa dùng để chốt
        if (s.aiming || ticks - s.lockedTick <= 1) {
            event.setCancelled(true);
        }
        if (!s.aiming || event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        if (event.getAction().isRightClick()) {
            lockAim(event.getPlayer(), s);
        } else if (ticks - s.droppedTick > 1) { // vứt đồ cũng vung tay
            cancelAim(event.getPlayer(), s);
        }
    }

    @EventHandler
    public void onDropItem(PlayerDropItemEvent event) {
        Session s = aiming(event.getPlayer());
        if (s != null) {
            s.droppedTick = ticks;
        }
    }

    /** Phím F chốt được từ xa, kể cả khi tay không. */
    @EventHandler
    public void onSwap(PlayerSwapHandItemsEvent event) {
        Session s = aiming(event.getPlayer());
        if (s != null) {
            event.setCancelled(true);
            lockAim(event.getPlayer(), s);
        }
    }

    @EventHandler
    public void onScroll(PlayerItemHeldEvent event) {
        Session s = aiming(event.getPlayer());
        if (s != null && event.getPlayer().isSneaking()) {
            event.setCancelled(true);
            int delta = Math.floorMod(event.getNewSlot() - event.getPreviousSlot(), 9);
            rotateAim(event.getPlayer(), delta <= 4 ? 1 : 3);
        }
    }

    /** Xoay công trình đang ngắm theo số phần tư vòng. */
    public void rotateAim(Player player, int turns) {
        Session s = aiming(player);
        if (s != null) {
            retransform(player, s, s.placement.mirror(),
                    Rotation.values()[(s.placement.rotation().ordinal() + turns) % 4]);
        }
    }

    public void confirm(Player player) {
        Session s = require(player);
        if (s == null) {
            return;
        }
        if (s.aiming) {
            lockAim(player, s);
            return;
        }
        if (!s.preview || s.confirming) {
            messages.get().send(player, "nothing-to-confirm");
            return;
        }
        if (!allowed(player, s.placement, s.source)) {
            return;
        }
        UUID id = player.getUniqueId();
        Placement placement = s.placement.withLayer(0);
        s.confirming = true;
        CompletableFuture.supplyAsync(() -> store.confirm(id, placement, s.viaPermission), db)
                .whenComplete((ok, error) -> scheduler.global(() -> {
                    s.confirming = false;
                    if (error != null) {
                        logger.log(Level.SEVERE, "Không xác nhận được vị trí", error);
                        send(id, "database-error");
                    } else if (!ok) {
                        send(id, "no-uses");
                    } else {
                        send(id, "confirmed");
                        if (sessions.get(id) == s) {
                            s.preview = false;
                            s.placement = placement;
                            s.plannedAt = null;
                            renderer.preview(id, false);
                            engine.hide(id);
                            changed(s);
                        }
                    }
                }));
    }

    /** Gỡ hình chiếu khi người chơi không còn quyền với bản thiết kế. */
    public void revoke(UUID id, String blueprintId) {
        loading.remove(id, blueprintId);
        Session s = sessions.get(id);
        if (s != null && s.placement.blueprintId().equals(blueprintId)) {
            drop(id);
        }
    }

    /** Vị trí đã tốn lượt thì không được dời hay xoay. */
    private Session movable(Player player) {
        Session s = require(player);
        if (s != null && s.limited && (!s.preview || s.confirming)) {
            messages.get().send(player, "locked");
            return null;
        }
        return s;
    }

    /** Xoay và lật tối đa 100.000 block, chỉ chạy khi người chơi ra lệnh. */
    /**
     * Xoay và lật ngoài luồng chính: với công trình lớn việc này tốn hàng chục ms.
     * Trong lúc chờ, {@code view} là null và chưa có block nào được tính.
     */
    private void transform(UUID id, Session s) {
        s.viewRevision++;
        s.view = null;
        // Đang có tác vụ thì không tạo thêm: nó sẽ tự chạy lại với hướng mới nhất
        if (!s.transforming) {
            runTransform(id, s);
        }
    }

    private void runTransform(UUID id, Session s) {
        s.transforming = true;
        int revision = s.viewRevision;
        Transform transform = new Transform(s.placement.mirror(), s.placement.rotation());
        Blueprint source = s.source;
        scheduler.async(() -> {
            Blueprint view;
            try {
                view = transform.apply(source);
            } catch (RuntimeException e) {
                logger.log(Level.SEVERE, "Không xoay được công trình", e);
                scheduler.global(() -> s.transforming = false);
                return;
            }
            scheduler.global(() -> {
                s.transforming = false;
                if (sessions.get(id) != s) {
                    return;
                }
                if (s.viewRevision != revision) {
                    runTransform(id, s);
                    return;
                }
                s.occluding = view.palette().stream().filter(state -> {
                    BlockData data = renderer.data(state);
                    return data != null && data.getMaterial().isOccluding();
                }).collect(Collectors.toSet());
                s.view = view;
                s.dirty = true;
            });
        });
    }

    private Session require(Player player) {
        Session s = sessions.get(player.getUniqueId());
        if (s == null) {
            messages.get().send(player, "no-placement");
        }
        return s;
    }

    private void changed(Session s) {
        s.revision++;
        s.targets = Map.of();
        s.notice = null;
        s.dirty = true;
        s.lastActive = System.nanoTime();
    }

    public void remove(Player player) {
        // Kể cả khi chưa hiện lại được, người chơi vẫn gỡ hẳn được
        UUID owner = player.getUniqueId();
        write("bỏ hình chiếu đã cất", () -> suspended.discard(owner));
        if (require(player) != null) {
            drop(player.getUniqueId());
            messages.get().send(player, "removed");
        }
    }

    public void moveToTarget(Player player) {
        Session s = movable(player);
        if (s != null && !s.aiming) {
            s.previous = s.placement;
            startAiming(player, s);
        }
    }

    public void move(Player player, String direction, int amount) {
        Session s = movable(player);
        if (s == null) {
            return;
        }
        if (s.aiming) {
            messages.get().send(player, "aim-first");
            return;
        }
        Vec3i o = s.placement.origin();
        Vec3i next = switch (direction) {
            case "east" -> new Vec3i(o.x() + amount, o.y(), o.z());
            case "west" -> new Vec3i(o.x() - amount, o.y(), o.z());
            case "up" -> new Vec3i(o.x(), o.y() + amount, o.z());
            case "down" -> new Vec3i(o.x(), o.y() - amount, o.z());
            case "south" -> new Vec3i(o.x(), o.y(), o.z() + amount);
            case "north" -> new Vec3i(o.x(), o.y(), o.z() - amount);
            default -> null;
        };
        if (next == null) {
            messages.get().send(player, "invalid-value");
            return;
        }
        Placement moved = s.placement.withOrigin(next);
        if (!allowed(player, moved, s.source)) {
            return;
        }
        s.placement = moved;
        changed(s);
    }

    /** Sau khi chốt, mỗi lần xoay phải tính lại cả công trình. Đang ngắm thì chỉ khung đổi. */
    private boolean mayTurn(Player player, Session s) {
        if (s.aiming || turnCooldown.tryUse(player.getUniqueId())) {
            return true;
        }
        messages.get().send(player, "cooldown");
        return false;
    }

    public void rotate(Player player) {
        Session s = movable(player);
        if (s != null && mayTurn(player, s)) {
            Rotation next = Rotation.values()[(s.placement.rotation().ordinal() + 1) % 4];
            retransform(player, s, s.placement.mirror(), next);
        }
    }

    public void mirror(Player player, String axis) {
        Session s = movable(player);
        if (s == null) {
            return;
        }
        Mirror mirror = switch (axis) {
            case "x" -> Mirror.X;
            case "z" -> Mirror.Z;
            case "none" -> Mirror.NONE;
            default -> null;
        };
        if (mirror == null) {
            messages.get().send(player, "invalid-value");
            return;
        }
        if (mayTurn(player, s)) {
            retransform(player, s, mirror, s.placement.rotation());
        }
    }

    /** Giữ tâm hình chiếu đứng yên khi xoay. */
    private void retransform(Player player, Session s, Mirror mirror, Rotation rotation) {
        // Đang ngắm thì chỉ khung đổi; block được xoay một lần lúc chốt
        if (s.aiming) {
            s.placement = s.placement.withTransform(mirror, rotation, s.placement.origin());
            return;
        }
        Vec3i before = new Transform(s.placement.mirror(), s.placement.rotation()).size(s.source.size());
        Vec3i after = new Transform(mirror, rotation).size(s.source.size());
        Vec3i o = s.placement.origin();
        Placement turned = s.placement.withTransform(mirror, rotation, new Vec3i(
                o.x() + (before.x() - after.x()) / 2, o.y(), o.z() + (before.z() - after.z()) / 2));
        if (!allowed(player, turned, s.source)) {
            return;
        }
        s.placement = turned;
        transform(player.getUniqueId(), s);
        changed(s);
    }

    /** {@code value}: up, down, all hoặc số tầng bắt đầu từ 1. */
    public void layer(Player player, String value) {
        Session s = require(player);
        if (s == null) {
            return;
        }
        int height = s.source.size().y();
        int current = s.placement.layer();
        int next;
        try {
            next = switch (value) {
                case "all" -> Placement.ALL_LAYERS;
                case "up" -> Math.min(height - 1, current + 1);
                case "down" -> Math.max(0, current - 1);
                default -> Math.max(1, Math.min(height, Integer.parseInt(value))) - 1;
            };
        } catch (NumberFormatException e) {
            messages.get().send(player, "invalid-value");
            return;
        }
        s.placement = s.placement.withLayer(next);
        changed(s);
        messages.get().send(player, "layer",
                "layer", next < 0 ? "*" : Integer.toString(next + 1), "layers", Integer.toString(height));
    }

    public void list(Player player) {
        UUID id = player.getUniqueId();
        boolean admin = player.hasPermission("ghostbuild.admin");
        List<String> byPermission = repository.all().stream()
                .filter(i -> !admin && player.hasPermission(i.permission()))
                .map(BlueprintInfo::id)
                .toList();
        CompletableFuture.supplyAsync(() -> store.list(id), db)
                .whenComplete((owned, error) -> scheduler.global(() -> {
                    if (error != null) {
                        logger.log(Level.SEVERE, "Không đọc được danh sách", error);
                        send(id, "database-error");
                        return;
                    }
                    send(id, "owned", "ids", join(Stream.concat(
                            owned.stream().map(o -> o.blueprintId()
                                    + " (" + (o.limited() ? Integer.toString(o.remaining()) : "∞") + ")"),
                            byPermission.stream().filter(b -> owned.stream()
                                    .noneMatch(o -> o.blueprintId().equals(b))))));
                    if (admin) {
                        send(id, "list", "ids", join(repository.all().stream().map(BlueprintInfo::id)));
                    }
                }));
    }

    private static String join(Stream<String> values) {
        String joined = values.collect(Collectors.joining(", "));
        return joined.isEmpty() ? "-" : joined;
    }

    /** Hình chiếu đã chốt vị trí. */
    public record Build(Blueprint view, UUID world, Vec3i origin, int layer) {
    }

    /** Rỗng khi đang ngắm, đang xem trước (chưa tốn lượt) hoặc đang xoay. */
    public Optional<Build> build(UUID id) {
        Session s = sessions.get(id);
        if (s == null || s.aiming || s.preview || s.confirming || s.view == null) {
            return Optional.empty();
        }
        return Optional.of(new Build(s.view, s.placement.world(), s.placement.origin(), s.placement.layer()));
    }

    /** Người này còn hình chiếu hay không (kể cả đang ngắm hoặc đang xoay). */
    public boolean active(UUID id) {
        return sessions.containsKey(id);
    }

    /** Đang được tự động xây thì không tính là bỏ không. */
    public void touch(UUID id) {
        Session s = sessions.get(id);
        if (s != null) {
            s.lastActive = System.nanoTime();
        }
    }

    public String[] stats() {
        return new String[]{
                "placements", Integer.toString(sessions.size()),
                "displays", Integer.toString(engine.displayCount() * 2),
                "queue", Integer.toString(engine.queueLength()),
                "time", String.format("%.2f", engine.lastTickMillis()),
                "state", throttle.state().name()};
    }

    private void write(String action, Runnable work) {
        db.execute(() -> {
            try {
                work.run();
            } catch (RuntimeException e) {
                logger.log(Level.SEVERE, "Không " + action + " được", e);
            }
        });
    }

    /** Cất vị trí đã chọn. Đang ngắm lần đầu thì chưa có gì để cất. */
    private void suspend(UUID id) {
        Session s = sessions.get(id);
        if (s == null || keepMinutes == 0) {
            return;
        }
        Placement placement = s.aiming ? s.previous : s.placement;
        // Đã xây xong thì không cất, kẻo mỗi lần vào lại BuildCompletedEvent bắn thêm một lần
        if (placement == null || progress.completed(id)) {
            return;
        }
        long now = System.currentTimeMillis();
        write("cất hình chiếu", () -> suspended.suspend(id, placement, now));
    }

    private record Resume(SessionStore.Saved saved, Optional<AccessService.Access> access,
                          Optional<Placement> site) {
    }

    /** Hiện lại hình chiếu đã cất, sau khi kiểm tra hạn và quyền hiện tại. */
    public void resume(Player player) {
        UUID id = player.getUniqueId();
        boolean admin = player.hasPermission("ghostbuild.admin");
        Set<String> permitted = admin ? Set.of() : repository.all().stream()
                .filter(info -> player.hasPermission(info.permission()))
                .map(BlueprintInfo::id)
                .collect(Collectors.toSet());
        UsagePolicy fallback = ownershipSettings.get().usage();
        int keep = keepMinutes;
        CompletableFuture.supplyAsync(() -> {
            SessionStore.Saved saved = suspended.suspended(id).orElse(null);
            if (saved == null) {
                return null;
            }
            String blueprint = saved.placement().blueprintId();
            BlueprintInfo info = repository.find(blueprint).orElse(null);
            if (info == null || ResumeRules.expired(saved.savedAt(), System.currentTimeMillis(), keep)) {
                suspended.discard(id);
                return null;
            }
            return new Resume(saved, access.resolve(id, blueprint, permitted.contains(blueprint),
                    info.usage(fallback)), store.site(id, blueprint));
        }, db).whenComplete((found, error) -> scheduler.global(() -> {
            if (error != null) {
                logger.log(Level.SEVERE, "Không đọc được hình chiếu đã cất", error);
                send(id, "database-error");
            } else if (found != null) {
                resume(id, found);
            }
        }));
    }

    private void resume(UUID id, Resume found) {
        Player player = Bukkit.getPlayer(id);
        // Người chơi đã tự đặt cái khác trong lúc chờ database
        if (player == null || sessions.containsKey(id) || loading.containsKey(id)) {
            return;
        }
        Placement saved = found.saved().placement();
        BlueprintInfo info = repository.find(saved.blueprintId()).orElse(null);
        // World chưa nạp thì giữ lại, thử ở lần vào sau
        if (info == null || Bukkit.getWorld(saved.world()) == null) {
            return;
        }
        AccessService.Access granted = found.access().orElse(null);
        var mode = ResumeRules.decide(saved, granted, found.site(),
                player.hasPermission("ghostbuild.admin")).orElse(null);
        if (mode == null) {
            write("bỏ hình chiếu đã cất", () -> suspended.discard(id));
            messages.get().send(player, "not-owned");
            return;
        }
        if (sessions.size() + loading.size() >= settings.maxActivePlacements()) {
            messages.get().send(player, "server-busy");
            return;
        }
        boolean preview = mode == ResumeRules.Mode.PREVIEW;
        loading.put(id, info.id());
        load(id, info, new Start(preview ? saved.withLayer(Placement.ALL_LAYERS) : saved,
                mode != ResumeRules.Mode.UNLIMITED, preview,
                granted != null && granted.viaPermission(), true));
    }

    public void shutdown() {
        // Tắt server hoặc reload plugin cũng cất như khi thoát
        List.copyOf(sessions.keySet()).forEach(this::suspend);
        loading.clear();
        sessions.values().forEach(PlacementController::removeOutline);
        if (overview != null) {
            overview.endAll();
        }
        sessions.clear();
        progress.clear();
        engine.clear();
    }

    private static void removeOutline(Session s) {
        if (s.outline != null) {
            s.outline.remove();
        }
    }

    private void drop(UUID id) {
        endOverview(id);
        Session removed = sessions.remove(id);
        if (removed != null) {
            removeOutline(removed);
        }
        progress.remove(id);
        engine.hide(id);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        resume(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        suspend(event.getPlayer().getUniqueId());
        drop(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        blockChanged(event.getPlayer(), event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        blockChanged(event.getPlayer(), event.getBlock());
    }

    /** Engine xử lý ở tick sau, khi thế giới đã đổi xong. */
    private void blockChanged(Player actor, Block block) {
        Vec3i p = position(block);
        progress.blockChanged(block.getWorld().getUID(), p);
        sessions.forEach((id, s) -> {
            if (s.placement.world().equals(block.getWorld().getUID())) {
                engine.invalidate(id, p);
                if (id.equals(actor.getUniqueId())) {
                    s.lastActive = System.nanoTime();
                }
            }
        });
    }

    /** Ô phía trên block đang nhìn, hoặc chỗ đang đứng. */
    private static Vec3i target(Player player) {
        Block block = player.getTargetBlockExact(32);
        if (block == null) {
            return position(player.getLocation().getBlock());
        }
        return new Vec3i(block.getX(), block.getY() + 1, block.getZ());
    }

    private static Vec3i position(Block block) {
        return new Vec3i(block.getX(), block.getY(), block.getZ());
    }

    private static long distanceSquared(Vec3i a, Vec3i b) {
        long x = a.x() - b.x();
        long y = a.y() - b.y();
        long z = a.z() - b.z();
        return x * x + y * y + z * z;
    }
}
