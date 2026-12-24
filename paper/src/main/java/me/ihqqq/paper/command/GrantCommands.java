package me.ihqqq.paper.command;

import me.ihqqq.core.config.OwnershipSettings;
import me.ihqqq.core.model.BlueprintInfo;
import me.ihqqq.core.port.BlueprintRepository;
import me.ihqqq.core.port.OwnershipStore;
import me.ihqqq.paper.Messages;
import me.ihqqq.paper.adapter.Scheduler;
import me.ihqqq.paper.render.PlacementController;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;

import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Lệnh cấp và thu hồi quyền, chạy được từ console để plugin shop khác gọi. */
public final class GrantCommands {

    private final BlueprintRepository repository;
    private final OwnershipStore store;
    private final PlacementController placements;
    private final Executor db;
    private final Scheduler scheduler;
    private final Supplier<Messages> messages;
    private final Supplier<OwnershipSettings> settings;
    private final Logger logger;

    public GrantCommands(BlueprintRepository repository, OwnershipStore store, PlacementController placements,
                         Executor db, Scheduler scheduler, Supplier<Messages> messages,
                         Supplier<OwnershipSettings> settings, Logger logger) {
        this.repository = repository;
        this.store = store;
        this.placements = placements;
        this.db = db;
        this.scheduler = scheduler;
        this.messages = messages;
        this.settings = settings;
        this.logger = logger;
    }

    /** @param uses null là theo giới hạn của bản thiết kế */
    public void give(CommandSender sender, String playerName, String blueprintId, Integer uses) {
        UUID player = resolve(playerName);
        BlueprintInfo info = repository.find(blueprintId).orElse(null);
        if (player == null) {
            messages.get().send(sender, "player-not-found");
        } else if (info == null) {
            messages.get().send(sender, "not-found", "id", blueprintId);
        } else {
            int amount = uses != null ? uses : info.usage(settings.get().usage()).maxPlacements();
            run(sender, blueprintId, "give " + playerName + " " + blueprintId, () -> {
                boolean granted = store.grant(player, blueprintId, amount);
                return granted ? "given" : "already-owned";
            });
        }
    }

    public void revoke(CommandSender sender, String playerName, String blueprintId) {
        UUID player = resolve(playerName);
        if (player == null) {
            messages.get().send(sender, "player-not-found");
            return;
        }
        run(sender, blueprintId, "revoke " + playerName + " " + blueprintId, () -> {
            if (!store.revoke(player, blueprintId)) {
                return "nothing-to-revoke";
            }
            scheduler.global(() -> placements.revoke(player, blueprintId));
            return "revoked";
        });
    }

    public void usage(CommandSender sender, String blueprintId, String value) {
        Integer max;
        try {
            max = switch (value.toLowerCase()) {
                case "default" -> null;
                case "unlimited" -> -1;
                default -> Integer.parseInt(value);
            };
        } catch (NumberFormatException e) {
            max = 0;
        }
        if (max != null && max != -1 && max <= 0) {
            messages.get().send(sender, "invalid-value");
            return;
        }
        Integer result = max;
        run(sender, blueprintId, "usage " + blueprintId, () -> {
            BlueprintInfo info = repository.find(blueprintId).orElse(null);
            if (info == null) {
                return "not-found";
            }
            try {
                repository.save(info.withMaxPlacements(result));
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
            return "saved";
        });
    }

    /** Ghi trên một luồng database duy nhất để các lệnh không ghi đè nhau. */
    private void run(CommandSender sender, String blueprintId, String action, Supplier<String> work) {
        db.execute(() -> {
            String key;
            try {
                key = work.get();
                logger.info(action + " -> " + key);
            } catch (RuntimeException e) {
                logger.log(Level.SEVERE, "Lệnh thất bại: " + action, e);
                key = "database-error";
            }
            String message = key;
            scheduler.global(() -> messages.get().send(sender, message, "id", blueprintId));
        });
    }

    /** Tên người đã từng vào server, hoặc UUID. */
    private static UUID resolve(String name) {
        OfflinePlayer player = Bukkit.getPlayerExact(name);
        if (player == null) {
            player = Bukkit.getOfflinePlayerIfCached(name);
        }
        if (player != null) {
            return player.getUniqueId();
        }
        try {
            return UUID.fromString(name);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
