package me.ihqqq.paper.command;

import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import me.ihqqq.core.model.BlueprintInfo;
import me.ihqqq.core.model.Ownership;
import me.ihqqq.core.port.BlueprintRepository;
import me.ihqqq.core.port.OwnershipStore;
import me.ihqqq.paper.GhostBuildPlugin;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** Gợi ý khi bấm Tab. */
final class CommandSuggestions {

    private final GhostBuildPlugin plugin;

    CommandSuggestions(GhostBuildPlugin plugin) {
        this.plugin = plugin;
    }

    SuggestionProvider<CommandSourceStack> fixed(String... values) {
        return (context, builder) -> offer(builder, List.of(values));
    }

    SuggestionProvider<CommandSourceStack> players() {
        return (context, builder) -> offer(builder,
                Bukkit.getOnlinePlayers().stream().map(Player::getName).toList());
    }

    /** Mọi bản thiết kế, cho lệnh admin. */
    SuggestionProvider<CommandSourceStack> blueprints() {
        return (context, builder) -> offer(builder, allIds());
    }

    /** Bản thiết kế người chơi dùng được; admin thấy tất cả. Không lộ tên bản chưa sở hữu. */
    SuggestionProvider<CommandSourceStack> owned() {
        return (context, builder) -> {
            CommandSender sender = context.getSource().getSender();
            if (!(sender instanceof Player player) || player.hasPermission("ghostbuild.admin")) {
                return offer(builder, allIds());
            }
            BlueprintRepository repository = plugin.blueprints();
            OwnershipStore store = plugin.ownership();
            Set<String> ids = new LinkedHashSet<>(repository.all().stream()
                    .filter(info -> player.hasPermission(info.permission()))
                    .map(BlueprintInfo::id)
                    .toList());
            return CompletableFuture.supplyAsync(() -> store.list(player.getUniqueId()), plugin.databaseExecutor())
                    .thenCompose(list -> {
                        list.stream().map(Ownership::blueprintId).forEach(ids::add);
                        return offer(builder, ids);
                    });
        };
    }

    private List<String> allIds() {
        return plugin.blueprints().all().stream().map(BlueprintInfo::id).toList();
    }

    private static CompletableFuture<Suggestions> offer(SuggestionsBuilder builder, Collection<String> values) {
        String typed = builder.getRemaining().toLowerCase(Locale.ROOT);
        values.stream().filter(v -> v.toLowerCase(Locale.ROOT).startsWith(typed)).forEach(builder::suggest);
        return builder.buildFuture();
    }
}
