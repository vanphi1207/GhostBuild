package me.ihqqq.paper.command;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import me.ihqqq.paper.GhostBuildPlugin;
import me.ihqqq.paper.render.PlacementController;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.function.BiConsumer;

public final class GhostBuildCommand {

    private final GhostBuildPlugin plugin;

    public GhostBuildCommand(GhostBuildPlugin plugin) {
        this.plugin = plugin;
    }

    public LiteralCommandNode<CommandSourceStack> node() {
        CommandSuggestions tab = new CommandSuggestions(plugin);
        return Commands.literal("gb")
                .then(use("list").executes(c -> player(c, PlacementController::list)))
                .then(use("place")
                        .then(Commands.argument("id", StringArgumentType.word())
                                .suggests(tab.owned())
                                .executes(c -> player(c, (p, player) -> p.place(player, text(c, "id"), false)))
                                .then(Commands.literal("new").executes(c -> player(c,
                                        (p, player) -> p.place(player, text(c, "id"), true))))))
                .then(use("confirm").executes(c -> player(c, PlacementController::confirm)))
                .then(use("progress").executes(c -> player(c, (p, player) -> p.progress().report(player))))
                .then(use("materials")
                        .executes(c -> player(c, (p, player) -> p.progress().materials(player, 1)))
                        .then(Commands.argument("page", IntegerArgumentType.integer(1))
                                .executes(c -> player(c, (p, player) -> p.progress()
                                        .materials(player, IntegerArgumentType.getInteger(c, "page"))))))
                .then(Commands.literal("easy")
                        .requires(x -> x.getSender().hasPermission("ghostbuild.easyplace"))
                        .executes(c -> player(c, (p, player) -> plugin.easyPlace().toggle(player))))
                .then(Commands.literal("auto")
                        .requires(x -> x.getSender().hasPermission("ghostbuild.autobuild"))
                        .executes(c -> player(c, (p, player) -> plugin.autoBuild().toggle(player))))
                .then(Commands.literal("chest")
                        .requires(x -> x.getSender().hasPermission("ghostbuild.easyplace")
                                || x.getSender().hasPermission("ghostbuild.autobuild"))
                        .executes(c -> player(c, (p, player) -> plugin.chestLinks().toggle(player)))
                        .then(Commands.literal("clear")
                                .executes(c -> player(c, (p, player) -> plugin.chestLinks().clear(player)))))
                .then(use("remove").executes(c -> player(c, PlacementController::remove)))
                .then(use("move")
                        .executes(c -> player(c, PlacementController::moveToTarget))
                        .then(Commands.argument("direction", StringArgumentType.word())
                                .suggests(tab.fixed("north", "south", "east", "west", "up", "down"))
                                .executes(c -> player(c, (p, player) -> p.move(player, text(c, "direction"), 1)))
                                .then(Commands.argument("amount", IntegerArgumentType.integer(1, 64))
                                        .executes(c -> player(c, (p, player) -> p.move(player,
                                                text(c, "direction"),
                                                IntegerArgumentType.getInteger(c, "amount")))))))
                .then(use("rotate").executes(c -> player(c, PlacementController::rotate)))
                .then(use("mirror")
                        .then(Commands.argument("axis", StringArgumentType.word())
                                .suggests(tab.fixed("x", "z", "none"))
                                .executes(c -> player(c, (p, player) -> p.mirror(player, text(c, "axis"))))))
                .then(use("layer")
                        .then(Commands.argument("value", StringArgumentType.word())
                                .suggests(tab.fixed("up", "down", "all"))
                                .executes(c -> player(c, (p, player) -> p.layer(player, text(c, "value"))))))
                .then(Commands.literal("admin")
                        .requires(s -> s.getSender().hasPermission("ghostbuild.admin"))
                        .then(Commands.literal("add")
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .then(Commands.argument("file", StringArgumentType.greedyString())
                                                .executes(c -> {
                                                    plugin.importer().add(c.getSource().getSender(),
                                                            text(c, "id"), text(c, "file"));
                                                    return 1;
                                                }))))
                        .then(Commands.literal("info")
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .suggests(tab.blueprints())
                                        .executes(c -> {
                                            plugin.importer().info(c.getSource().getSender(), text(c, "id"));
                                            return 1;
                                        })))
                        .then(Commands.literal("usage")
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .suggests(tab.blueprints())
                                        .then(Commands.argument("value", StringArgumentType.word())
                                                .suggests(tab.fixed("unlimited", "default"))
                                                .executes(c -> {
                                                    plugin.grants().usage(c.getSource().getSender(),
                                                            text(c, "id"), text(c, "value"));
                                                    return 1;
                                                }))))
                        .then(Commands.literal("give")
                                .then(Commands.argument("player", StringArgumentType.word())
                                        .suggests(tab.players())
                                        .then(Commands.argument("id", StringArgumentType.word())
                                                .suggests(tab.blueprints())
                                                .executes(c -> {
                                                    plugin.grants().give(c.getSource().getSender(),
                                                            text(c, "player"), text(c, "id"), null);
                                                    return 1;
                                                })
                                                .then(Commands.argument("uses", IntegerArgumentType.integer(1, 1000))
                                                        .executes(c -> {
                                                            plugin.grants().give(c.getSource().getSender(),
                                                                    text(c, "player"), text(c, "id"),
                                                                    IntegerArgumentType.getInteger(c, "uses"));
                                                            return 1;
                                                        })))))
                        .then(Commands.literal("revoke")
                                .then(Commands.argument("player", StringArgumentType.word())
                                        .suggests(tab.players())
                                        .then(Commands.argument("id", StringArgumentType.word())
                                                .suggests(tab.blueprints())
                                                .executes(c -> {
                                                    plugin.grants().revoke(c.getSource().getSender(),
                                                            text(c, "player"), text(c, "id"));
                                                    return 1;
                                                }))))
                        .then(Commands.literal("stats")
                                .executes(c -> {
                                    plugin.messages().send(c.getSource().getSender(), "stats",
                                            plugin.placements().stats());
                                    return 1;
                                }))
                        .then(Commands.literal("reload")
                                .executes(c -> {
                                    plugin.reload();
                                    plugin.messages().send(c.getSource().getSender(), "reloaded");
                                    return 1;
                                })))
                .build();
    }

    private static LiteralArgumentBuilder<CommandSourceStack> use(String name) {
        return Commands.literal(name).requires(s -> s.getSender().hasPermission("ghostbuild.use"));
    }

    private static String text(CommandContext<CommandSourceStack> context, String name) {
        return StringArgumentType.getString(context, name);
    }

    private int player(CommandContext<CommandSourceStack> context, BiConsumer<PlacementController, Player> action) {
        CommandSender sender = context.getSource().getSender();
        if (sender instanceof Player player) {
            action.accept(plugin.placements(), player);
        } else {
            plugin.messages().send(sender, "players-only");
        }
        return 1;
    }
}
