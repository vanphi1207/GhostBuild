package me.ihqqq.core.service;

import me.ihqqq.core.model.BlockState;
import me.ihqqq.core.model.Blueprint;
import me.ihqqq.core.model.Vec3i;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public final class ProgressTracker {

    public enum Status { UNKNOWN, MISSING, CORRECT, WRONG }

    public interface Checker {
        Status check(Vec3i position, BlockState target);
    }

    private final Blueprint view;
    private final Vec3i origin;
    private final int[] cells;
    private final Status[] statuses;
    private final int[] counts = new int[Status.values().length];
    private int cursor;
    private boolean passed;

    public ProgressTracker(Blueprint view, Vec3i origin) {
        this.view = view;
        this.origin = origin;
        Vec3i size = view.size();
        cells = new int[view.blockCount()];
        int found = 0;
        for (int i = 0; i < size.x() * size.y() * size.z(); i++) {
            if (!target(i).isAir()) {
                cells[found++] = i;
            }
        }
        statuses = new Status[found];
        java.util.Arrays.fill(statuses, Status.UNKNOWN);
        counts[Status.UNKNOWN.ordinal()] = found;
    }

    private BlockState target(int index) {
        Vec3i size = view.size();
        return view.get(index % size.x(), index / size.x() / size.z(), index / size.x() % size.z());
    }

    private Vec3i position(int index) {
        Vec3i size = view.size();
        return new Vec3i(origin.x() + index % size.x(), origin.y() + index / size.x() / size.z(),
                origin.z() + index / size.x() % size.z());
    }

    private int slot(Vec3i position) {
        Vec3i size = view.size();
        int x = position.x() - origin.x();
        int y = position.y() - origin.y();
        int z = position.z() - origin.z();
        if (x < 0 || y < 0 || z < 0 || x >= size.x() || y >= size.y() || z >= size.z()) {
            return -1;
        }
        return java.util.Arrays.binarySearch(cells, x + size.x() * (z + size.z() * y));
    }

    /** true nếu một ô đã biết trạng thái vừa đổi. */
    private boolean update(int slot, Checker checker) {
        Status next = checker.check(position(cells[slot]), target(cells[slot]));
        Status old = statuses[slot];
        if (next == Status.UNKNOWN || next == old) {
            return false;
        }
        statuses[slot] = next;
        counts[old.ordinal()]--;
        counts[next.ordinal()]++;
        return old != Status.UNKNOWN;
    }

    public boolean recheck(Vec3i position, Checker checker) {
        int slot = slot(position);
        return slot >= 0 && update(slot, checker);
    }

    /** Kiểm tra tối đa {@code limit} ô, quay vòng. */
    public void scan(Checker checker, int limit, BooleanSupplier hasTime, Consumer<Vec3i> changed) {
        for (int i = 0; i < Math.min(limit, cells.length) && hasTime.getAsBoolean(); i++) {
            if (update(cursor, checker)) {
                changed.accept(position(cells[cursor]));
            }
            if (++cursor == cells.length) {
                cursor = 0;
                passed = true;
            }
        }
    }

    public int total() {
        return cells.length;
    }

    public int count(Status status) {
        return counts[status.ordinal()];
    }

    public boolean passed() {
        return passed;
    }

    public boolean complete() {
        return cells.length > 0 && count(Status.CORRECT) == cells.length;
    }

    public void forEach(BiConsumer<BlockState, Status> action) {
        for (int i = 0; i < cells.length; i++) {
            action.accept(target(cells[i]), statuses[i]);
        }
    }

    public record Cell(Vec3i position, BlockState target) {
    }

    public List<Cell> nearest(Status status, Vec3i from, int limit) {
        List<Cell> found = new ArrayList<>();
        for (int i = 0; i < cells.length; i++) {
            if (statuses[i] == status) {
                found.add(new Cell(position(cells[i]), target(cells[i])));
            }
        }
        found.sort(Comparator.comparingLong(c -> {
            long x = c.position().x() - from.x();
            long y = c.position().y() - from.y();
            long z = c.position().z() - from.z();
            return x * x + y * y + z * z;
        }));
        return found.subList(0, Math.min(limit, found.size()));
    }
}
