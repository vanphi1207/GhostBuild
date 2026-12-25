package me.ihqqq.paper.easy;

import me.ihqqq.core.model.BlockState;
import me.ihqqq.core.model.Vec3i;
import me.ihqqq.core.service.MaterialUnits;
import me.ihqqq.core.service.PlaceRules;
import me.ihqqq.paper.render.PlacementController;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.BoundingBox;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Phần đặt block dùng chung cho Easy Place và tự động xây. */
final class BlockPlacer {

    record Part(Block block, BlockData data) {
    }

    record Plan(List<Part> parts, Material item, int units) {
        Part first() {
            return parts.get(0);
        }

        boolean supported() {
            return FloatingBlocks.supported(first().block(), first().data());
        }
    }

    /** Một trong hai: có plan, hoặc có khóa câu báo lỗi (null nghĩa là bỏ qua im lặng). */
    record Result(Plan plan, String problem) {
        private static Result fail(String problem) {
            return new Result(null, problem);
        }
    }

    private final FloatingBlocks floating;
    private final Map<BlockState, Optional<BlockData>> cache = new HashMap<>();

    BlockPlacer(FloatingBlocks floating) {
        this.floating = floating;
    }

    /** null nếu block không tồn tại ở phiên bản này. Không được sửa đối tượng trả về. */
    BlockData data(BlockState state) {
        return cache.computeIfAbsent(state, s -> {
            try {
                return Optional.of(Bukkit.createBlockData(s.asString()));
            } catch (IllegalArgumentException e) {
                return Optional.empty();
            }
        }).orElse(null);
    }

    /** Block mong muốn tại vị trí trong thế giới, null nếu ngoài công trình hoặc là không khí. */
    static BlockState target(PlacementController.Build build, Vec3i p) {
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

    Result prepare(World world, PlacementController.Build build, Vec3i cell) {
        BlockState at = target(build, cell);
        if (at == null) {
            return Result.fail(null);
        }
        Vec3i move = PlaceRules.toPrimary(at);
        Vec3i primary = new Vec3i(cell.x() + move.x(), cell.y() + move.y(), cell.z() + move.z());
        BlockState wanted = target(build, primary);
        BlockState clean = wanted == null ? null : PlaceRules.placeable(wanted).orElse(null);
        if (clean == null) {
            return Result.fail("easy-manual");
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
                return Result.fail("easy-manual");
            }
            states.add(otherClean);
            positions.add(other);
        }
        List<Part> parts = new ArrayList<>();
        for (int i = 0; i < states.size(); i++) {
            Vec3i p = positions.get(i);
            if (p.y() < world.getMinHeight() || p.y() >= world.getMaxHeight()
                    || !world.isChunkLoaded(p.x() >> 4, p.z() >> 4)) {
                return Result.fail(null);
            }
            Block block = world.getBlockAt(p.x(), p.y(), p.z());
            BlockData data = data(states.get(i));
            if (data == null) {
                return Result.fail("easy-manual");
            }
            // Cỏ, dây leo... vẫn "replaceable" sau khi đặt, không chặn thì bị trừ đồ lần nữa
            if (!block.isReplaceable() || block.getType() == data.getMaterial()
                    || !world.getWorldBorder().isInside(block.getLocation())) {
                return Result.fail("easy-blocked");
            }
            if (data.getMaterial().isSolid() && !world.getNearbyEntities(BoundingBox.of(block),
                    entity -> entity instanceof LivingEntity).isEmpty()) {
                return Result.fail("easy-blocked");
            }
            parts.add(new Part(block, data));
        }
        Material item = parts.get(0).data().getPlacementMaterial();
        int units = MaterialUnits.of(wanted);
        if (item.isAir() || !item.isItem() || units <= 0) {
            return Result.fail("easy-manual");
        }
        return new Result(new Plan(parts, item, units), null);
    }

    /** Đặt rồi phát BlockPlaceEvent để plugin bảo vệ và ghi log xử lý; bị hủy thì trả lại như cũ. */
    boolean apply(Player player, Plan plan) {
        List<Part> parts = plan.parts();
        boolean unsupported = !plan.supported();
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
                    block.getRelative(BlockFace.DOWN), new ItemStack(plan.item()), player, true,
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

    static int available(List<Inventory> sources, Material item) {
        int total = 0;
        for (Inventory inventory : sources) {
            total += ChestLinks.countIn(inventory, item);
        }
        return total;
    }

    static void take(List<Inventory> sources, Material item, int units) {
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
}
