package me.ihqqq.paper.command;

import me.ihqqq.api.event.BlueprintRegisteredEvent;
import me.ihqqq.core.model.Blueprint;
import me.ihqqq.core.model.BlueprintInfo;
import me.ihqqq.core.port.BlueprintRepository;
import me.ihqqq.core.service.BlueprintCache;
import me.ihqqq.core.service.ImportService;
import me.ihqqq.paper.Messages;
import me.ihqqq.paper.adapter.Scheduler;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;

import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/** Các phương thức công khai được gọi trên luồng chính. */
public final class BlueprintImporter {

    private static final Pattern ID = Pattern.compile("[a-z0-9_-]{1,32}");

    private final Scheduler scheduler;
    private final BlueprintRepository repository;
    private final Supplier<ImportService> service;
    private final Supplier<BlueprintCache> cache;
    private final Supplier<Messages> messages;
    private final Logger logger;
    private final Set<String> pending;

    public BlueprintImporter(Scheduler scheduler, BlueprintRepository repository, Supplier<ImportService> service,
                             Supplier<BlueprintCache> cache, Supplier<Messages> messages, Logger logger) {
        this.scheduler = scheduler;
        this.repository = repository;
        this.service = service;
        this.cache = cache;
        this.messages = messages;
        this.logger = logger;
        this.pending = new java.util.HashSet<>();
    }

    public void add(CommandSender sender, String id, String fileName) {
        if (!ID.matcher(id).matches()) {
            messages.get().send(sender, "invalid-id");
            return;
        }
        if (repository.find(id).isPresent() || !pending.add(id)) {
            messages.get().send(sender, "id-exists", "id", id);
            return;
        }
        ImportService current = service.get();
        messages.get().send(sender, "loading", "file", fileName);
        scheduler.async(() -> {
            try {
                ImportService.Preflight preflight = current.preflight(fileName);
                scheduler.global(() -> validate(sender, id, fileName, current, preflight));
            } catch (Exception e) {
                fail(sender, id, e);
            }
        });
    }

    /** Luồng chính: hỏi server xem từng block trong palette có tồn tại không. */
    private void validate(CommandSender sender, String id, String fileName,
                          ImportService current, ImportService.Preflight preflight) {
        List<String> unknown = preflight.header().palette().stream().filter(state -> {
            try {
                Bukkit.createBlockData(state);
                return false;
            } catch (IllegalArgumentException e) {
                return true;
            }
        }).toList();
        if (!unknown.isEmpty()) {
            messages.get().send(sender, "unknown-blocks",
                    "count", Integer.toString(unknown.size()),
                    "blocks", String.join(", ", unknown.stream().limit(10).toList()));
            logger.warning(fileName + " có block không tồn tại ở phiên bản này: " + unknown);
        }
        scheduler.async(() -> {
            try {
                Blueprint blueprint = current.load(preflight);
                BlueprintInfo info = new BlueprintInfo(id, fileName, blueprint.size(), blueprint.blockCount());
                repository.save(info);
                cache.get().put(id, blueprint);
                scheduler.global(() -> {
                    pending.remove(id);
                    messages.get().send(sender, "added", "id", id, "blocks", Integer.toString(info.blockCount()));
                    Bukkit.getPluginManager().callEvent(new BlueprintRegisteredEvent(id));
                });
            } catch (Exception e) {
                fail(sender, id, e);
            }
        });
    }

    private void fail(CommandSender sender, String id, Exception e) {
        logger.log(Level.WARNING, "Không nạp được blueprint " + id, e);
        scheduler.global(() -> {
            pending.remove(id);
            messages.get().send(sender, "load-failed", "reason", String.valueOf(e.getMessage()));
        });
    }

    public void info(CommandSender sender, String id) {
        repository.find(id).ifPresentOrElse(i -> messages.get().send(sender, "info",
                        "id", i.id(), "file", i.fileName(),
                        "size", i.size().x() + "x" + i.size().y() + "x" + i.size().z(),
                        "blocks", Integer.toString(i.blockCount())),
                () -> messages.get().send(sender, "not-found", "id", id));
    }
}
