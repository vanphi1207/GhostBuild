package me.ihqqq.paper.render;

import me.ihqqq.core.model.Vec3i;
import me.ihqqq.core.service.Aiming;
import me.ihqqq.paper.Messages;
import me.ihqqq.paper.adapter.Scheduler;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Đưa người chơi lên điểm nhìn bao quát khi đang ngắm vị trí, rồi trả về chỗ cũ.
 * Trong lúc đó chỉ được nhìn và bay gần điểm nhìn: không tấn công, nhặt đồ hay dùng lệnh khác.
 * Chỗ cũ được lưu trên người chơi để khôi phục cả khi server tắt đột ngột.
 */
public final class Overview implements AimCamera, Listener {

    private static final double LEASH = 24;
    private static final long COMBAT_MILLIS = 10_000;
    private static final List<String> ALLOWED_COMMANDS = List.of("/gb", "/ghostbuild", "/ghostbuild:gb");

    private record State(Location from, Location vantage, boolean allowFlight, boolean flying) {
    }

    private final NamespacedKey key;
    private final Scheduler scheduler;
    private final Supplier<Messages> messages;
    private final Consumer<Player> abort;
    private final Map<UUID, State> states = new HashMap<>();
    private final Map<UUID, Long> lastHurt = new HashMap<>();
    /** Đang tự dịch chuyển, để không coi là plugin khác kéo người chơi đi. */
    private boolean moving;

    public Overview(Plugin plugin, Scheduler scheduler, Supplier<Messages> messages, Consumer<Player> abort) {
        this.key = new NamespacedKey(plugin, "overview_return");
        this.scheduler = scheduler;
        this.messages = messages;
        this.abort = abort;
    }

    @Override
    public boolean active(Player player) {
        return states.containsKey(player.getUniqueId());
    }

    @Override
    public void start(Player player, Vec3i size) {
        if (active(player) || !player.hasPermission("ghostbuild.overview")
                || player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        boolean fighting = System.currentTimeMillis()
                - lastHurt.getOrDefault(player.getUniqueId(), 0L) < COMBAT_MILLIS;
        boolean airborne = !player.getAllowFlight()
                && player.getLocation().subtract(0, 0.2, 0).getBlock().isPassable();
        Location vantage = fighting || airborne || player.isInsideVehicle() || player.isGliding()
                || player.isDead() ? null : vantage(player, size);
        if (vantage == null) {
            messages.get().send(player, "overview-unavailable");
            return;
        }
        State state = new State(player.getLocation(), vantage, player.getAllowFlight(), player.isFlying());
        save(player, state);
        player.setAllowFlight(true);
        player.setFlying(true);
        if (teleport(player, vantage)) {
            states.put(player.getUniqueId(), state);
        } else {
            restoreFlight(player, state);
        }
    }

    /** Giữ người chơi quanh điểm nhìn. */
    @Override
    public void leash(Player player) {
        State state = states.get(player.getUniqueId());
        if (state != null && (!player.getWorld().equals(state.vantage().getWorld())
                || player.getLocation().distanceSquared(state.vantage()) > LEASH * LEASH)) {
            teleport(player, state.vantage());
            messages.get().send(player, "overview-leash");
        }
    }

    @Override
    public void end(Player player) {
        State state = states.remove(player.getUniqueId());
        if (state != null) {
            giveBack(player, state);
        }
    }

    @Override
    public void endAll() {
        for (UUID id : List.copyOf(states.keySet())) {
            Player player = org.bukkit.Bukkit.getPlayer(id);
            if (player != null) {
                end(player);
            }
        }
    }

    private void giveBack(Player player, State state) {
        // Bị plugin khác chặn dịch chuyển thì rơi chậm để không mất máu
        if (!teleport(player, state.from())) {
            player.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 600, 0));
        }
        restoreFlight(player, state);
    }

    private void restoreFlight(Player player, State state) {
        boolean natural = player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR;
        boolean allow = natural || state.allowFlight();
        player.setAllowFlight(allow);
        player.setFlying(allow && state.flying());
        player.setFallDistance(0);
        player.getPersistentDataContainer().remove(key);
    }

    private boolean teleport(Player player, Location to) {
        moving = true;
        try {
            return player.teleport(to);
        } finally {
            moving = false;
        }
    }

    /** Lùi về sau và lên cao; thu gần dần nếu vướng. Không bao giờ đi xuyên tường hay nạp chunk mới. */
    static Location vantage(Player player, Vec3i size) {
        World world = player.getWorld();
        Location from = player.getLocation();
        Vector forward = player.getFacing().getDirection();
        Aiming.Vantage wanted = Aiming.vantage(size);
        double depth = Math.abs(forward.getX()) > 0.5 ? size.x() : size.z();
        for (double factor = 1; factor >= 0.25; factor -= 0.25) {
            double back = wanted.back() * factor;
            double up = wanted.up() * factor;
            Location to = from.clone().add(forward.clone().multiply(-back)).add(0, up, 0);
            if (to.getY() >= world.getMaxHeight() - 2 || !world.getWorldBorder().isInside(to)
                    || !world.isChunkLoaded(to.getBlockX() >> 4, to.getBlockZ() >> 4)
                    || !to.getBlock().isPassable() || !to.clone().add(0, 1, 0).getBlock().isPassable()) {
                continue;
            }
            Vector path = to.toVector().subtract(from.toVector());
            if (world.rayTraceBlocks(player.getEyeLocation(), path, path.length(), FluidCollisionMode.NEVER, true)
                    != null) {
                continue;
            }
            to.setYaw(from.getYaw());
            to.setPitch((float) Math.toDegrees(Math.atan2(up, back + depth / 2)));
            return to;
        }
        return null;
    }

    private void save(Player player, State state) {
        Location l = state.from();
        player.getPersistentDataContainer().set(key, PersistentDataType.STRING, String.join(";",
                l.getWorld().getUID().toString(), Double.toString(l.getX()), Double.toString(l.getY()),
                Double.toString(l.getZ()), Float.toString(l.getYaw()), Float.toString(l.getPitch()),
                Boolean.toString(state.allowFlight()), Boolean.toString(state.flying())));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        String saved = player.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (saved == null) {
            return;
        }
        String[] v = saved.split(";");
        World world = org.bukkit.Bukkit.getWorld(UUID.fromString(v[0]));
        if (world == null) {
            return;
        }
        Location from = new Location(world, Double.parseDouble(v[1]), Double.parseDouble(v[2]),
                Double.parseDouble(v[3]), Float.parseFloat(v[4]), Float.parseFloat(v[5]));
        giveBack(player, new State(from, from, Boolean.parseBoolean(v[6]), Boolean.parseBoolean(v[7])));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        end(event.getPlayer());
        lastHurt.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        if (active(player) && event.getCause() == EntityDamageEvent.DamageCause.FALL) {
            event.setCancelled(true);
            return;
        }
        lastHurt.put(player.getUniqueId(), System.currentTimeMillis());
        if (active(player)) {
            scheduler.global(() -> abort.accept(player));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onAttack(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player player && active(player)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onUseEntity(PlayerInteractEntityEvent event) {
        if (active(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player && active(player)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        String command = event.getMessage().split(" ", 2)[0].toLowerCase(Locale.ROOT);
        if (active(event.getPlayer()) && !ALLOWED_COMMANDS.contains(command)) {
            event.setCancelled(true);
            messages.get().send(event.getPlayer(), "overview-command");
        }
    }

    /** Plugin khác kéo đi thì không trả về chỗ cũ nữa. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        if (!moving && active(player)) {
            restoreFlight(player, states.remove(player.getUniqueId()));
            scheduler.global(() -> abort.accept(player));
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        State state = states.remove(event.getEntity().getUniqueId());
        if (state != null) {
            restoreFlight(event.getEntity(), state);
            scheduler.global(() -> abort.accept(event.getEntity()));
        }
    }
}
