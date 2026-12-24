package me.ihqqq.core.service;

import me.ihqqq.core.config.RenderSettings;
import me.ihqqq.core.model.BlockState;
import me.ihqqq.core.model.Vec3i;
import me.ihqqq.core.port.HologramRenderer;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongSupplier;

public final class HologramEngine<H> {

    private static final class View<H> {
        private Map<Vec3i, BlockState> candidates = Map.of();
        private final Map<Vec3i, H> shown = new HashMap<>();
        private final Set<Vec3i> pending = new LinkedHashSet<>();
        private final Set<Vec3i> selected = new HashSet<>();
        /** Phần ứng viên chưa lọc, null khi đã lọc xong. */
        private Iterator<Map.Entry<Vec3i, BlockState>> unchecked;
    }

    /** Số ô được lọc mỗi tick, theo bội số của số lượt tạo. */
    private static final int CHECKS_PER_SPAWN = 10;

    private final HologramRenderer<H> renderer;
    private final LongSupplier clock;
    private final Map<UUID, View<H>> views = new LinkedHashMap<>();
    private final Deque<H> removals = new ArrayDeque<>();
    private RenderSettings settings;
    private int shownCount;
    private int turn;
    private long lastTickNanos;

    public HologramEngine(HologramRenderer<H> renderer, RenderSettings settings, LongSupplier nanoClock) {
        this.renderer = renderer;
        this.settings = settings;
        this.clock = nanoClock;
    }

    public void configure(RenderSettings value) {
        this.settings = value;
    }

    /**
     * Thay toàn bộ danh sách block muốn hiện, {@code candidates} xếp gần trước.
     * Việc hỏi thế giới xem ô nào còn cần hiện được chia ra các tick sau.
     */
    public void show(UUID viewer, Map<Vec3i, BlockState> candidates) {
        View<H> view = views.computeIfAbsent(viewer, id -> new View<>());
        view.candidates = candidates;
        view.pending.clear();
        view.selected.clear();
        view.unchecked = candidates.entrySet().iterator();
        var iterator = view.shown.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (!candidates.containsKey(entry.getKey()) || !renderer.alive(entry.getValue())) {
                removals.add(entry.getValue());
                iterator.remove();
                shownCount--;
            }
        }
    }

    /** Lọc dần các ứng viên, chia đều cho người xem (P2). */
    private void select(long deadline) {
        List<UUID> order = views.entrySet().stream()
                .filter(e -> e.getValue().unchecked != null).map(Map.Entry::getKey).toList();
        if (order.isEmpty()) {
            return;
        }
        int share = Math.max(1, settings.maxSpawnsPerTick() * CHECKS_PER_SPAWN / order.size());
        for (int i = 0; i < order.size() && clock.getAsLong() < deadline; i++) {
            UUID viewer = order.get(Math.floorMod(turn + i, order.size()));
            View<H> view = views.get(viewer);
            for (int n = 0; n < share && view.unchecked.hasNext()
                    && view.selected.size() < settings.maxPerPlayer() && clock.getAsLong() < deadline; n++) {
                var entry = view.unchecked.next();
                Vec3i position = entry.getKey();
                if (renderer.needed(viewer, position, entry.getValue())) {
                    view.selected.add(position);
                    if (!view.shown.containsKey(position)) {
                        view.pending.add(position);
                    }
                } else {
                    discard(view, position);
                }
            }
            if (!view.unchecked.hasNext() || view.selected.size() >= settings.maxPerPlayer()) {
                view.unchecked = null;
                for (Vec3i position : List.copyOf(view.shown.keySet())) {
                    if (!view.selected.contains(position)) {
                        discard(view, position);
                    }
                }
            }
        }
    }

    private void discard(View<H> view, Vec3i position) {
        H old = view.shown.remove(position);
        if (old != null) {
            removals.add(old);
            shownCount--;
        }
    }

    public void invalidate(UUID viewer, Vec3i position) {
        View<H> view = views.get(viewer);
        if (view == null || !view.candidates.containsKey(position)) {
            return;
        }
        discard(view, position);
        view.selected.add(position);
        view.pending.add(position);
    }

    public void hide(UUID viewer) {
        View<H> view = views.remove(viewer);
        if (view != null) {
            removals.addAll(view.shown.values());
            shownCount -= view.shown.size();
        }
    }

    public void clear() {
        List.copyOf(views.keySet()).forEach(this::hide);
        removals.forEach(renderer::remove);
        removals.clear();
    }

    public void tick(Throttle.State state) {
        long start = clock.getAsLong();
        long deadline = start + settings.timeBudgetMs() * 1_000_000L;
        int limit = state == Throttle.State.SLOW
                ? Math.max(1, settings.maxSpawnsPerTick() / 4) : settings.maxSpawnsPerTick();
        // Lọc trước để ô thừa bị xóa ngay trong tick này; chừa nửa thời gian cho việc còn lại
        if (state != Throttle.State.PAUSED) {
            select(start + (deadline - start) / 2);
        }
        int removed = 0;
        while (!removals.isEmpty() && removed < settings.maxSpawnsPerTick()
                && (removed == 0 || clock.getAsLong() < deadline)) {
            renderer.remove(removals.poll());
            removed++;
        }
        if (state != Throttle.State.PAUSED) {
            spawn(limit, deadline);
        }
        lastTickNanos = clock.getAsLong() - start;
    }

    private void spawn(int limit, long deadline) {
        List<UUID> order = new ArrayList<>(views.keySet());
        int spawned = 0;
        boolean progressed = true;
        while (progressed) {
            progressed = false;
            for (int i = 0; i < order.size(); i++) {
                if (spawned >= limit || shownCount >= settings.maxGlobal() || clock.getAsLong() >= deadline) {
                    turn++;
                    return;
                }
                UUID viewer = order.get(Math.floorMod(turn + i, order.size()));
                View<H> view = views.get(viewer);
                if (view.pending.isEmpty() || view.shown.size() >= settings.maxPerPlayer()) {
                    continue;
                }
                var iterator = view.pending.iterator();
                Vec3i position = iterator.next();
                iterator.remove();
                progressed = true;
                BlockState block = view.candidates.get(position);
                if (view.shown.containsKey(position) || !renderer.needed(viewer, position, block)) {
                    continue;
                }
                H handle = renderer.spawn(viewer, position, block);
                if (handle != null) {
                    view.shown.put(position, handle);
                    shownCount++;
                    spawned++;
                }
            }
        }
        turn++;
    }

    public int displayCount() {
        return shownCount + removals.size();
    }

    public int queueLength() {
        return removals.size() + views.values().stream().mapToInt(v -> v.pending.size()).sum();
    }

    public double lastTickMillis() {
        return lastTickNanos / 1_000_000.0;
    }
}
