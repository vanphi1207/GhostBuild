package me.ihqqq.core.service;

import me.ihqqq.core.config.RenderSettings;
import me.ihqqq.core.model.BlockState;
import me.ihqqq.core.model.Vec3i;
import me.ihqqq.core.port.HologramRenderer;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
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
    }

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

    /** Thay toàn bộ danh sách block muốn hiện, {@code candidates} xếp gần trước. */
    public void show(UUID viewer, Map<Vec3i, BlockState> candidates) {
        View<H> view = views.computeIfAbsent(viewer, id -> new View<>());
        view.candidates = candidates;
        view.pending.clear();
        Set<Vec3i> selected = new LinkedHashSet<>();
        for (var entry : candidates.entrySet()) {
            if (selected.size() >= settings.maxPerPlayer()) {
                break;
            }
            if (renderer.needed(viewer, entry.getKey(), entry.getValue())) {
                selected.add(entry.getKey());
            }
        }
        var iterator = view.shown.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (!selected.contains(entry.getKey()) || !renderer.alive(entry.getValue())) {
                removals.add(entry.getValue());
                iterator.remove();
                shownCount--;
            }
        }
        selected.stream().filter(p -> !view.shown.containsKey(p)).forEach(view.pending::add);
    }

    public void invalidate(UUID viewer, Vec3i position) {
        View<H> view = views.get(viewer);
        if (view == null || !view.candidates.containsKey(position)) {
            return;
        }
        H old = view.shown.remove(position);
        if (old != null) {
            removals.add(old);
            shownCount--;
        }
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
