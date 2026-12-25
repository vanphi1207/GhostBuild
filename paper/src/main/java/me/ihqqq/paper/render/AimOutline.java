package me.ihqqq.paper.render;

import me.ihqqq.core.model.Box;
import me.ihqqq.core.model.Vec3i;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

final class AimOutline {

    private static final float THICK = 0.08f;

    private final Plugin plugin;
    private final List<BlockDisplay> parts = new ArrayList<>();
    private Vec3i size;
    private String front;
    private List<Box> shape;
    private boolean glow;
    private Location last;

    AimOutline(Plugin plugin) {
        this.plugin = plugin;
    }

    /**
     * @param newShape hình dạng công trình đã gộp thành hộp, null thì chỉ vẽ khung
     */
    void update(Player player, Vec3i origin, Vec3i newSize, String newFront, List<Box> newShape, boolean newGlow) {
        Location location = new Location(player.getWorld(), origin.x(), origin.y(), origin.z());
        // Không tự nạp chunk
        if (!player.getWorld().isChunkLoaded(origin.x() >> 4, origin.z() >> 4)) {
            remove();
            return;
        }
        boolean rebuild = parts.isEmpty() || !newSize.equals(size) || !newFront.equals(front)
                || !Objects.equals(newShape, shape) || newGlow != glow
                || parts.stream().anyMatch(d -> !d.isValid() || !d.getWorld().equals(player.getWorld()));
        if (!rebuild) {
            // Chỉ gửi gói dịch chuyển khi vị trí thật sự đổi; client tự nội suy cho mượt
            if (!location.equals(last)) {
                parts.forEach(d -> d.teleport(location));
                last = location;
            }
            return;
        }
        remove();
        size = newSize;
        front = newFront;
        shape = newShape;
        glow = newGlow;
        last = location;
        float w = size.x();
        float h = size.y();
        float l = size.z();
        if (shape == null) {
            float half = THICK / 2;
            for (float x = 0; x <= 1; x++) {
                for (float y = 0; y <= 1; y++) {
                    edge(player, location, x * h, y * l, w, h, l, half);
                }
            }
            part(player, location, Material.LIGHT_BLUE_STAINED_GLASS, null, 0, 0, 0, w, 0.05f, l);
        } else {
            for (Box box : shape) {
                // Thu vào một chút để hai hộp kề nhau không nhấp nháy mặt chung
                float inset = 0.002f;
                part(player, location, Material.LIGHT_BLUE_STAINED_GLASS, glow ? Color.AQUA : null,
                        box.min().x() + inset, box.min().y() + inset, box.min().z() + inset,
                        box.max().x() - box.min().x() + 1 - 2 * inset,
                        box.max().y() - box.min().y() + 1 - 2 * inset,
                        box.max().z() - box.min().z() + 1 - 2 * inset);
            }
        }
        boolean alongX = front.equals("north") || front.equals("south");
        part(player, location, Material.YELLOW_CONCRETE, Color.YELLOW,
                front.equals("east") ? w - 0.2f : 0, 0.05f, front.equals("south") ? l - 0.2f : 0,
                alongX ? w : 0.2f, 0.2f, alongX ? 0.2f : l);
    }

    /** Ba cạnh song song với ba trục cho mỗi cặp (a, b). */
    private void edge(Player player, Location at, float atY, float atZ, float w, float h, float l, float half) {
        boolean top = atY > 0;
        boolean far = atZ > 0;
        part(player, at, Material.SEA_LANTERN, Color.AQUA, -half, atY - half, atZ - half, w + THICK, THICK, THICK);
        part(player, at, Material.SEA_LANTERN, Color.AQUA,
                (top ? w : 0) - half, -half, atZ - half, THICK, h + THICK, THICK);
        part(player, at, Material.SEA_LANTERN, Color.AQUA,
                (far ? w : 0) - half, atY - half, -half, THICK, THICK, l + THICK);
    }

    private void part(Player player, Location at, Material material, Color glow,
                      float x, float y, float z, float sx, float sy, float sz) {
        BlockDisplay display = player.getWorld().spawn(at, BlockDisplay.class, d -> {
            d.setVisibleByDefault(false);
            d.setPersistent(false);
            d.setBlock(material.createBlockData());
            d.setTeleportDuration(3);
            d.setViewRange(4);
            d.setTransformation(new Transformation(new Vector3f(x, y, z), new Quaternionf(),
                    new Vector3f(sx, sy, sz), new Quaternionf()));
            if (glow != null) {
                d.setGlowColorOverride(glow);
                d.setGlowing(true);
            }
        });
        player.showEntity(plugin, display);
        parts.add(display);
    }

    void remove() {
        parts.forEach(BlockDisplay::remove);
        parts.clear();
    }
}
