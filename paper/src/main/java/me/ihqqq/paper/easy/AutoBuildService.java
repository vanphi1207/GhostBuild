package me.ihqqq.paper.easy;

import me.ihqqq.core.config.AutoBuildSettings;
import me.ihqqq.core.config.RenderSettings;
import me.ihqqq.core.model.BlockState;
import me.ihqqq.core.model.Blueprint;
import me.ihqqq.core.model.Vec3i;
import me.ihqqq.core.service.BlockMatcher;
import me.ihqqq.core.service.MaterialUnits;
import me.ihqqq.core.service.PlaceRules;
import me.ihqqq.core.service.Throttle;
import me.ihqqq.paper.Messages;
import me.ihqqq.paper.adapter.Scheduler;
import me.ihqqq.paper.render.PlacementController;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Tự xây từ rương đã liên kết. Chạy trên luồng chính nhưng có trần cứng cho cả server:
 * số block đặt, số ô xét và thời gian mỗi tick, nên thêm người chơi không làm tải tăng theo.
 */
public final class AutoBuildService implements Listener {

    /** Hỏi lại quyền mở rương sau chừng này tick. */
    private static final int PERMISSION_TICKS = 100;

    private static final class Job {
        private Blueprint view;
        private UUID world;
        private Vec3i origin;
        /** Chỉ số các ô không phải không khí, từ tầng thấp lên; null khi đang tính. */
        private int[] cells;
        private int cursor;
        private long sleepUntil;
        private long nextPlace;
        private long chestsUntil;
        private List<Location> chests = List.of();
        private final Set<Integer> denied = new HashSet<>();
        private String lastReport;
        // Thống kê của lượt quét hiện tại
        private boolean floatingPass;
        private int placed;
        private int left;
        private int unsupported;
        private int unloaded;
        private final Set<Material> missing = new LinkedHashSet<>();

        private void newPass() {
            cursor = 0;
            placed = 0;
            left = 0;
            unsupported = 0;
            unloaded = 0;
            missing.clear();
        }
    }

    private static final class Budget {
        private int places;
        private int scans;
        private long deadline;
    }

    private final Scheduler scheduler;
    private final PlacementController placements;
    private final ChestLinks chests;
    private final BlockPlacer placer;
    private final Supplier<Messages> messages;
    private final Supplier<AutoBuildSettings> settings;
    private final Supplier<RenderSettings> performance;
    private final Throttle throttle = new Throttle();
    private final Map<UUID, Job> jobs = new LinkedHashMap<>();
    private int turn;

    public AutoBuildService(Scheduler scheduler, PlacementController placements, ChestLinks chests,
                            FloatingBlocks floating, Supplier<Messages> messages,
                            Supplier<AutoBuildSettings> settings, Supplier<RenderSettings> performance) {
        this.scheduler = scheduler;
        this.placements = placements;
        this.chests = chests;
        this.placer = new BlockPlacer(floating);
        this.messages = messages;
        this.settings = settings;
        this.performance = performance;
    }

    public void toggle(Player player) {
        UUID id = player.getUniqueId();
        if (!settings.get().enabled()) {
            messages.get().send(player, "feature-disabled");
        } else if (jobs.remove(id) != null) {
            messages.get().send(player, "auto-off");
        } else if (placements.build(id).isEmpty()) {
            messages.get().send(player, "progress-unavailable");
        } else {
            jobs.put(id, new Job());
            messages.get().send(player, "auto-on");
        }
    }

    public void tick() {
        if (jobs.isEmpty()) {
            return;
        }
        AutoBuildSettings config = settings.get();
        RenderSettings limits = performance.get();
        Throttle.State state = throttle.update(Bukkit.getAverageTickTime(), limits.throttle(),
                limits.slowMspt(), limits.pauseMspt(), limits.resumeMspt());
        if (!config.enabled() || state == Throttle.State.PAUSED) {
            return;
        }
        int interval = state == Throttle.State.SLOW ? config.intervalTicks() * 4 : config.intervalTicks();
        Budget budget = new Budget();
        budget.places = config.blocksPerTick();
        budget.scans = config.scanPerTick();
        budget.deadline = System.nanoTime() + config.timeBudgetMs() * 1_000_000L;
        List<UUID> order = List.copyOf(jobs.keySet());
        int share = Math.max(1, config.scanPerTick() / order.size());
        int start = turn++;
        for (int i = 0; i < order.size(); i++) {
            if (budget.places <= 0 || budget.scans <= 0 || System.nanoTime() >= budget.deadline) {
                // Lượt sau bắt đầu từ người chưa được phục vụ
                turn = start + i;
                return;
            }
            UUID id = order.get(Math.floorMod(start + i, order.size()));
            step(id, jobs.get(id), budget, share, interval);
        }
    }

    private void step(UUID id, Job job, Budget budget, int share, int interval) {
        Player player = Bukkit.getPlayer(id);
        if (player == null) {
            jobs.remove(id);
            return;
        }
        if (!placements.active(id)) {
            jobs.remove(id);
            messages.get().send(player, "auto-off");
            return;
        }
        var build = placements.build(id).orElse(null);
        if (build == null || !player.hasPermission("ghostbuild.autobuild")
                || player.getGameMode() == GameMode.SPECTATOR || player.getGameMode() == GameMode.ADVENTURE
                || !player.getWorld().getUID().equals(build.world())) {
            return;
        }
        if (job.view != build.view() || !build.origin().equals(job.origin) || !build.world().equals(job.world)) {
            prepareCells(id, job, build);
            return;
        }
        long now = Bukkit.getCurrentTick();
        if (job.cells == null || now < job.sleepUntil || now < job.nextPlace) {
            return;
        }
        if (now >= job.chestsUntil) {
            job.chests = chests.permitted(player);
            job.chestsUntil = now + PERMISSION_TICKS;
        }
        // Lấy lại kho đồ mỗi lần: rương có thể vừa bị phá hoặc chunk đã tắt
        List<Inventory> sources = chests.inventories(player, job.chests);
        if (sources.isEmpty()) {
            report(player, job, "auto-no-chest", Component.empty(), "");
            job.sleepUntil = now + settings.get().retryTicks();
            job.chestsUntil = 0;
            return;
        }
        Map<Material, Integer> stock = new EnumMap<>(Material.class);
        while (share-- > 0 && budget.scans > 0 && System.nanoTime() < budget.deadline) {
            if (job.cursor >= job.cells.length) {
                endPass(id, player, job, now);
                return;
            }
            int index = job.cells[job.cursor++];
            budget.scans--;
            if (attempt(player, job, build, index, sources, stock)) {
                budget.places--;
                job.nextPlace = now + interval;
                return;
            }
        }
    }

    /** true nếu đã thử đặt (tốn một lượt), kể cả khi plugin khác chặn. */
    private boolean attempt(Player player, Job job, PlacementController.Build build, int index,
                            List<Inventory> sources, Map<Material, Integer> stock) {
        Vec3i size = build.view().size();
        int x = index % size.x();
        int z = index / size.x() % size.z();
        int y = index / size.x() / size.z();
        Vec3i cell = new Vec3i(build.origin().x() + x, build.origin().y() + y, build.origin().z() + z);
        World world = player.getWorld();
        if (cell.y() < world.getMinHeight() || cell.y() >= world.getMaxHeight()) {
            return false;
        }
        if (!world.isChunkLoaded(cell.x() >> 4, cell.z() >> 4)) {
            job.unloaded++;
            return false;
        }
        BlockState wanted = build.view().get(x, y, z);
        BlockData data = placer.data(wanted);
        if (data == null) {
            job.left++;
            return false;
        }
        Block block = world.getBlockAt(cell.x(), cell.y(), cell.z());
        Vec3i move = PlaceRules.toPrimary(wanted);
        // Đúng loại nhưng sai hướng thì chưa xong: người chơi phải phá và đặt lại
        if (block.getType() == data.getMaterial()) {
            if (!BlockMatcher.matches(wanted, BlockState.parse(block.getBlockData().getAsString()))) {
                job.left++;
            }
            return false;
        }
        // Nửa trên cửa / đầu giường được đặt cùng ô chính
        if (move.x() != 0 || move.y() != 0 || move.z() != 0) {
            return false;
        }
        Material item = data.getPlacementMaterial();
        int units = MaterialUnits.of(wanted);
        if (!block.isReplaceable() || job.denied.contains(index) || PlaceRules.placeable(wanted).isEmpty()
                || item.isAir() || !item.isItem() || units <= 0) {
            job.left++;
            return false;
        }
        // Kiểm tra vật liệu trước, rẻ hơn dựng plan và tìm entity
        if (stock.computeIfAbsent(item, m -> BlockPlacer.available(sources, m)) < units) {
            job.missing.add(item);
            return false;
        }
        var result = placer.prepare(world, build, cell);
        var plan = result.plan();
        if (plan == null) {
            job.left++;
            return false;
        }
        if (!plan.supported() && !job.floatingPass) {
            job.unsupported++;
            return false;
        }
        if (!placer.apply(player, plan)) {
            job.denied.add(index);
            job.left++;
            return true;
        }
        BlockPlacer.take(sources, plan.item(), plan.units());
        effect(plan);
        job.placed++;
        job.lastReport = null;
        placements.touch(player.getUniqueId());
        return true;
    }

    private void effect(BlockPlacer.Plan plan) {
        Location center = plan.first().block().getLocation().add(0.5, 0.5, 0.5);
        World world = center.getWorld();
        if (settings.get().particles()) {
            world.spawnParticle(Particle.SMOKE, center, 6, 0.3, 0.3, 0.3, 0.01);
        }
        if (settings.get().sound()) {
            // Dùng khóa dạng chuỗi để chạy được cả 1.21.x lẫn 26.x
            world.playSound(center, "minecraft:entity.item.pickup", SoundCategory.BLOCKS, 0.35f, 1.3f);
        }
    }

    private void endPass(UUID id, Player player, Job job, long now) {
        boolean floatingAllowed = chests.allowUnsupported();
        if (job.placed > 0) {
            job.floatingPass = false;
        } else if (!job.floatingPass && floatingAllowed && job.unsupported > 0
                && job.missing.isEmpty() && job.unloaded == 0) {
            // Chỉ cho đặt lơ lửng khi mọi thứ khác đã xong, kẻo đuốc mọc trước bức tường
            job.floatingPass = true;
        } else {
            job.floatingPass = false;
            job.sleepUntil = now + settings.get().retryTicks();
            if (!job.missing.isEmpty()) {
                Component names = Component.empty();
                int shown = 0;
                for (Material material : job.missing) {
                    if (shown == 3) {
                        names = names.append(Component.text(", ..."));
                        break;
                    }
                    names = names.append(Component.text(shown++ == 0 ? " " : ", "))
                            .append(Component.translatable(material.translationKey()));
                }
                report(player, job, "auto-missing", names, job.missing.toString());
            } else if (job.unloaded == 0) {
                int left = job.left + job.unsupported;
                if (left == 0) {
                    jobs.remove(id);
                    messages.get().send(player, "auto-done");
                } else {
                    report(player, job, "auto-left", Component.text(" " + left), Integer.toString(left));
                }
            }
        }
        job.newPass();
    }

    /** Chỉ nhắn khi tình trạng đổi, không lặp lại mỗi lượt. */
    private void report(Player player, Job job, String key, Component suffix, String detail) {
        String signature = key + detail;
        if (!signature.equals(job.lastReport)) {
            job.lastReport = signature;
            player.sendMessage(messages.get().component(key).append(suffix));
        }
    }

    /** Công trình có thể rất lớn nên lập danh sách ô ngoài luồng chính. */
    private void prepareCells(UUID id, Job job, PlacementController.Build build) {
        Blueprint view = build.view();
        job.view = view;
        job.origin = build.origin();
        job.world = build.world();
        job.cells = null;
        job.denied.clear();
        job.lastReport = null;
        job.floatingPass = false;
        job.sleepUntil = 0;
        job.chestsUntil = 0;
        job.newPass();
        scheduler.async(() -> {
            Vec3i size = view.size();
            int[] found = new int[view.blockCount()];
            int count = 0;
            int volume = size.x() * size.y() * size.z();
            for (int i = 0; i < volume; i++) {
                if (!view.get(i % size.x(), i / size.x() / size.z(), i / size.x() % size.z()).isAir()) {
                    found[count++] = i;
                }
            }
            scheduler.global(() -> {
                if (jobs.get(id) == job && job.view == view) {
                    job.cells = found;
                }
            });
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        jobs.remove(event.getPlayer().getUniqueId());
    }
}
