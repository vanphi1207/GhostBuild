package me.ihqqq.paper.progress;

import me.ihqqq.api.event.BuildCompletedEvent;
import me.ihqqq.core.config.ProgressSettings;
import me.ihqqq.core.model.BlockState;
import me.ihqqq.core.model.Blueprint;
import me.ihqqq.core.model.Vec3i;
import me.ihqqq.core.service.BlockMatcher;
import me.ihqqq.core.service.Cooldown;
import me.ihqqq.core.service.MaterialUnits;
import me.ihqqq.core.service.ProgressTracker;
import me.ihqqq.core.service.ProgressTracker.Status;
import me.ihqqq.paper.Messages;
import me.ihqqq.paper.adapter.Scheduler;
import me.ihqqq.paper.render.BlockDisplayRenderer;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import java.util.function.Function;
import java.util.function.ToIntFunction;

public final class ProgressService {

    private static final int PAGE = 10;
    private static final int[][] AROUND = {{0, 0, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0},
            {0, 0, 1}, {0, 0, -1}};

    private static final class Entry {
        private String blueprintId;
        private Blueprint view;
        private UUID world;
        private Vec3i origin;
        private boolean preview;
        private ProgressTracker tracker;
        private BossBar bar;
        private boolean announced;
        private int generation;
    }

    private record Change(UUID world, Vec3i position) {
    }

    private final Scheduler scheduler;
    private final BlockDisplayRenderer renderer;
    private final Supplier<Messages> messages;
    private final BiConsumer<UUID, Vec3i> redraw;
    private final Map<UUID, Entry> entries = new HashMap<>();
    private final Set<Change> changes = new HashSet<>();
    private ProgressSettings settings;
    private int turn;
    private long ticks;

    public ProgressService(Scheduler scheduler, BlockDisplayRenderer renderer, Supplier<Messages> messages,
                           BiConsumer<UUID, Vec3i> redraw, ProgressSettings settings) {
        this.scheduler = scheduler;
        this.renderer = renderer;
        this.messages = messages;
        this.redraw = redraw;
        this.settings = settings;
    }

    private Function<Player, ToIntFunction<Material>> stored = player -> material -> 0;
    private final Cooldown cooldown = new Cooldown(2000, System::nanoTime);

    /** Cách đếm vật phẩm trong rương liên kết. */
    public void chestCounter(Function<Player, ToIntFunction<Material>> counter) {
        stored = counter;
    }

    public void configure(ProgressSettings value) {
        settings = value;
    }

    /** Gọi mỗi tick cho hình chiếu đã chốt hoặc đang xem trước. */
    public void sync(UUID player, String blueprintId, Blueprint view, UUID world, Vec3i origin, boolean preview) {
        Entry e = entries.computeIfAbsent(player, id -> new Entry());
        if (e.view == view && world.equals(e.world) && origin.equals(e.origin) && preview == e.preview) {
            return;
        }
        e.blueprintId = blueprintId;
        e.view = view;
        e.world = world;
        e.origin = origin;
        e.preview = preview;
        e.announced = false;
        // Duyệt toàn bộ công trình nên dựng ngoài luồng chính
        e.tracker = null;
        int generation = ++e.generation;
        scheduler.async(() -> {
            ProgressTracker tracker = new ProgressTracker(view, origin);
            scheduler.global(() -> {
                if (entries.get(player) == e && e.generation == generation) {
                    e.tracker = tracker;
                }
            });
        });
    }

    public void remove(UUID player) {
        Entry e = entries.remove(player);
        if (e != null) {
            hideBar(Bukkit.getPlayer(player), e);
        }
    }

    /** true nếu công trình của người này đã xây xong. */
    public boolean completed(UUID player) {
        Entry e = entries.get(player);
        return e != null && !e.preview && e.tracker != null && e.tracker.complete();
    }

    public void clear() {
        List.copyOf(entries.keySet()).forEach(this::remove);
    }

    public void blockChanged(UUID world, Vec3i p) {
        if (entries.isEmpty()) {
            return;
        }
        for (int[] d : AROUND) {
            changes.add(new Change(world, new Vec3i(p.x() + d[0], p.y() + d[1], p.z() + d[2])));
        }
    }

    public void tick() {
        ticks++;
        entries.forEach((id, e) -> {
            if (e.preview || e.tracker == null) {
                return;
            }
            for (Change change : changes) {
                if (change.world().equals(e.world) && e.tracker.recheck(change.position(), checker(e.world))) {
                    redraw.accept(id, change.position());
                }
            }
        });
        changes.clear();
        scan();
        if (ticks % 10 == 0) {
            for (UUID id : List.copyOf(entries.keySet())) {
                Entry e = entries.get(id);
                if (e != null) {
                    show(id, e);
                }
            }
        }
    }

    private void scan() {
        List<UUID> order = entries.keySet().stream().filter(id -> !entries.get(id).preview && entries.get(id).tracker != null)
                .toList();
        if (order.isEmpty()) {
            return;
        }
        long deadline = System.nanoTime() + settings.timeBudgetMs() * 1_000_000L;
        int share = Math.max(1, settings.blocksPerTick() / order.size());
        for (int i = 0; i < order.size() && System.nanoTime() < deadline; i++) {
            UUID id = order.get(Math.floorMod(turn + i, order.size()));
            Entry e = entries.get(id);
            e.tracker.scan(checker(e.world), share, () -> System.nanoTime() < deadline,
                    position -> redraw.accept(id, position));
        }
        turn++;
    }

    private ProgressTracker.Checker checker(UUID worldId) {
        World world = Bukkit.getWorld(worldId);
        return (p, target) -> {
            if (world == null || !world.isChunkLoaded(p.x() >> 4, p.z() >> 4)) {
                return Status.UNKNOWN;
            }
            BlockData wanted = renderer.data(target);
            if (wanted == null) {
                return Status.UNKNOWN;
            }
            Block block = world.getBlockAt(p.x(), p.y(), p.z());
            if (block.getType() == wanted.getMaterial()
                    && BlockMatcher.matches(target, BlockState.parse(block.getBlockData().getAsString()))) {
                return Status.CORRECT;
            }
            return block.isReplaceable() ? Status.MISSING : Status.WRONG;
        };
    }

    private void show(UUID id, Entry e) {
        Player player = Bukkit.getPlayer(id);
        if (player == null || e.tracker == null) {
            return;
        }
        if (e.preview || !settings.bossbar()) {
            hideBar(player, e);
        }
        if (e.preview) {
            return;
        }
        ProgressTracker t = e.tracker;
        if (settings.bossbar()) {
            int correct = t.count(Status.CORRECT);
            Component title = messages.get().component("progress-bar", "id", e.blueprintId,
                    "percent", percent(correct, t.total()), "correct", Integer.toString(correct),
                    "total", Integer.toString(t.total()), "wrong", Integer.toString(t.count(Status.WRONG)));
            if (e.bar == null) {
                e.bar = BossBar.bossBar(title, 0, BossBar.Color.BLUE, BossBar.Overlay.PROGRESS);
                player.showBossBar(e.bar);
            }
            e.bar.name(title);
            e.bar.progress(t.total() == 0 ? 0 : Math.min(1f, (float) correct / t.total()));
        }
        if (t.complete() && !e.announced) {
            e.announced = true;
            messages.get().send(player, "completed", "id", e.blueprintId);
            Bukkit.getPluginManager().callEvent(new BuildCompletedEvent(id, e.blueprintId));
        }
    }

    private static void hideBar(Player player, Entry e) {
        if (player != null && e.bar != null) {
            player.hideBossBar(e.bar);
        }
        e.bar = null;
    }

    private static String percent(int part, int total) {
        // Làm tròn xuống để không báo 100% khi còn thiếu
        return Integer.toString(total == 0 ? 0 : (int) (100L * part / total));
    }

    public void report(Player player) {
        Entry e = require(player);
        if (e == null || !ready(player)) {
            return;
        }
        if (e.preview) {
            messages.get().send(player, "preview-hint");
            return;
        }
        ProgressTracker t = e.tracker;
        messages.get().send(player, "progress", "percent", percent(t.count(Status.CORRECT), t.total()),
                "correct", Integer.toString(t.count(Status.CORRECT)), "total", Integer.toString(t.total()),
                "missing", Integer.toString(t.count(Status.MISSING)),
                "wrong", Integer.toString(t.count(Status.WRONG)),
                "unknown", Integer.toString(t.count(Status.UNKNOWN)));
        if (!player.getWorld().getUID().equals(e.world)) {
            return;
        }
        Block feet = player.getLocation().getBlock();
        for (var cell : t.nearest(Status.WRONG, new Vec3i(feet.getX(), feet.getY(), feet.getZ()), 5)) {
            Vec3i p = cell.position();
            Component line = messages.get().component("wrong-line", "pos", p.x() + " " + p.y() + " " + p.z())
                    .append(Component.space()).append(name(renderer.data(cell.target()).getMaterial()));
            Block actual = player.getWorld().getBlockAt(p.x(), p.y(), p.z());
            // Cùng loại mà vẫn sai thì là sai hướng
            line = actual.getType() == renderer.data(cell.target()).getMaterial()
                    ? line.append(Component.space()).append(messages.get().component("wrong-direction"))
                    : line.append(Component.text(" ≠ ")).append(name(actual.getType()));
            player.sendMessage(line);
        }
    }

    /** Hai lệnh này duyệt cả công trình nên có chung thời gian chờ. */
    private boolean ready(Player player) {
        if (cooldown.tryUse(player.getUniqueId())) {
            return true;
        }
        messages.get().send(player, "cooldown");
        return false;
    }

    public void materials(Player player, int page) {
        Entry e = require(player);
        if (e == null || !ready(player)) {
            return;
        }
        Map<Material, int[]> totals = new EnumMap<>(Material.class);
        e.tracker.forEach((state, status) -> {
            BlockData data = renderer.data(state);
            int units = data == null ? 0 : MaterialUnits.of(state);
            Material item = units == 0 ? null : item(data);
            if (item != null) {
                int[] count = totals.computeIfAbsent(item, m -> new int[2]);
                count[0] += units;
                if (status == Status.CORRECT) {
                    count[1] += units;
                }
            }
        });
        List<Map.Entry<Material, int[]>> rows = new ArrayList<>(totals.entrySet());
        rows.removeIf(r -> r.getValue()[0] == r.getValue()[1]);
        rows.sort(Comparator.comparingInt((Map.Entry<Material, int[]> r) -> r.getValue()[0] - r.getValue()[1])
                .reversed());
        if (rows.isEmpty()) {
            messages.get().send(player, "materials-done");
            return;
        }
        int pages = (rows.size() + PAGE - 1) / PAGE;
        int current = Math.max(1, Math.min(page, pages));
        messages.get().send(player, "materials-title",
                "page", Integer.toString(current), "pages", Integer.toString(pages));
        ToIntFunction<Material> inChests = stored.apply(player);
        for (var row : rows.subList((current - 1) * PAGE, Math.min(rows.size(), current * PAGE))) {
            int remaining = row.getValue()[0] - row.getValue()[1];
            player.sendMessage(name(row.getKey()).append(messages.get().component("material-line",
                    "need", Integer.toString(remaining), "have", Integer.toString(carried(player, row.getKey())),
                    "chest", Integer.toString(inChests.applyAsInt(row.getKey())))));
        }
    }

    private Entry require(Player player) {
        Entry e = entries.get(player.getUniqueId());
        if (e == null) {
            messages.get().send(player, "progress-unavailable");
        } else if (e.tracker == null) {
            messages.get().send(player, "progress-loading");
            return null;
        }
        return e;
    }

    private static Material item(BlockData data) {
        Material block = data.getMaterial();
        Material item = block == Material.WATER ? Material.WATER_BUCKET
                : block == Material.LAVA ? Material.LAVA_BUCKET
                : block.name().startsWith("POTTED_") ? Material.FLOWER_POT
                : data.getPlacementMaterial();
        return item.isAir() ? null : item;
    }

    private static Component name(Material material) {
        return Component.translatable(material.translationKey());
    }

    private static int carried(Player player, Material material) {
        int count = 0;
        for (ItemStack stack : player.getInventory().getStorageContents()) {
            if (stack != null && stack.getType() == material) {
                count += stack.getAmount();
            }
        }
        return count;
    }
}
