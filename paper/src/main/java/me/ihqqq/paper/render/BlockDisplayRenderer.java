package me.ihqqq.paper.render;

import me.ihqqq.core.model.BlockState;
import me.ihqqq.core.model.Vec3i;
import me.ihqqq.core.port.HologramRenderer;
import me.ihqqq.core.service.BlockMatcher;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Block Display thu nhỏ, chỉ chủ nhân nhìn thấy và không được lưu vào thế giới. */
public final class BlockDisplayRenderer implements HologramRenderer<BlockDisplayRenderer.Ghost> {

    public record Ghost(BlockDisplay shell, BlockDisplay core) {
    }

    private static final float CORE_SCALE = 0.5f;

    private final Plugin plugin;
    /** Người đang xem trước: chỉ thấy vỏ kính, không thấy loại block. */
    private final Set<UUID> previews = new HashSet<>();
    private final Map<BlockState, Optional<BlockData>> data = new HashMap<>();

    public BlockDisplayRenderer(Plugin plugin) {
        this.plugin = plugin;
    }

    AimOutline outline() {
        return new AimOutline(plugin);
    }

    public void preview(UUID viewer, boolean value) {
        if (value) {
            previews.add(viewer);
        } else {
            previews.remove(viewer);
        }
    }

    /** null nếu block không tồn tại ở phiên bản này. */
    public BlockData data(BlockState state) {
        return data.computeIfAbsent(state, s -> {
            try {
                return Optional.of(Bukkit.createBlockData(s.asString()));
            } catch (IllegalArgumentException e) {
                return Optional.empty();
            }
        }).orElse(null);
    }

    @Override
    public boolean needed(UUID viewer, Vec3i p, BlockState state) {
        Player player = Bukkit.getPlayer(viewer);
        BlockData target = data(state);
        if (player == null || target == null) {
            return false;
        }
        World world = player.getWorld();
        if (p.y() < world.getMinHeight() || p.y() >= world.getMaxHeight()
                || !world.isChunkLoaded(p.x() >> 4, p.z() >> 4)) {
            return false;
        }
        // Đang xem trước thì không so với thế giới, kẻo ô biến mất làm lộ loại block đúng
        if (previews.contains(viewer)) {
            return true;
        }
        BlockData actual = world.getBlockAt(p.x(), p.y(), p.z()).getBlockData();
        return actual.getMaterial() != target.getMaterial()
                || !BlockMatcher.matches(state, BlockState.parse(actual.getAsString()));
    }

    /** Xanh: ô còn trống. Đỏ: đang có block sai loại hoặc sai hướng. */
    @Override
    public Ghost spawn(UUID viewer, Vec3i p, BlockState state) {
        Player player = Bukkit.getPlayer(viewer);
        if (player == null) {
            return null;
        }
        Block block = player.getWorld().getBlockAt(p.x(), p.y(), p.z());
        boolean wrong = !block.isReplaceable();
        Material glass = wrong ? Material.RED_STAINED_GLASS : Material.LIGHT_BLUE_STAINED_GLASS;
        // Vỏ lớn hơn một chút khi cần phủ lên block sai, nhỏ hơn một chút khi ô trống
        BlockDisplay shell = display(player, p, glass.createBlockData(), wrong ? 1.004f : 0.996f);
        shell.setGlowColorOverride(wrong ? Color.RED : Color.AQUA);
        shell.setGlowing(true);
        BlockDisplay core = wrong || previews.contains(viewer) ? null : display(player, p, data(state), CORE_SCALE);
        return new Ghost(shell, core);
    }

    private BlockDisplay display(Player player, Vec3i p, BlockData blockData, float scale) {
        float offset = (1 - scale) / 2;
        BlockDisplay display = player.getWorld().spawn(
                new Location(player.getWorld(), p.x(), p.y(), p.z()), BlockDisplay.class, d -> {
                    d.setVisibleByDefault(false);
                    d.setPersistent(false);
                    d.setBlock(blockData);
                    d.setBrightness(new Display.Brightness(15, 15));
                    d.setTransformation(new Transformation(new Vector3f(offset, offset, offset), new Quaternionf(),
                            new Vector3f(scale, scale, scale), new Quaternionf()));
                });
        player.showEntity(plugin, display);
        return display;
    }

    @Override
    public boolean alive(Ghost ghost) {
        return ghost.shell().isValid() && (ghost.core() == null || ghost.core().isValid());
    }

    @Override
    public void remove(Ghost ghost) {
        ghost.shell().remove();
        if (ghost.core() != null) {
            ghost.core().remove();
        }
    }
}
