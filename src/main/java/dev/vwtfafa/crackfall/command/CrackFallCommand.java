package dev.vwtfafa.crackfall.command;

import dev.vwtfafa.crackfall.Messages;
import dev.vwtfafa.crackfall.arena.ArenaManager;
import dev.vwtfafa.crackfall.game.Game;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

public final class CrackFallCommand implements TabExecutor {
    private static final List<String> ADMIN_COMMANDS =
            List.of("create", "pos1", "pos2", "setspawn", "setlobby", "save", "reset", "start");
    private static final List<String> PLAYER_COMMANDS = List.of("join", "leave");
    private final ArenaManager arenas;
    private final Game game;
    private final Messages messages;

    public CrackFallCommand(ArenaManager arenas, Game game, Messages messages) {
        this.arenas = arenas;
        this.game = game;
        this.messages = messages;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            messages.send(sender, "command.only-players");
            return true;
        }
        if (args.length == 0) {
            sendUsage(player);
            return true;
        }

        String sub = args[0].toLowerCase();
        if (sub.equals("join")) {
            game.join(player, args.length >= 2 ? args[1] : null);
            return true;
        }
        if (sub.equals("leave")) {
            game.leave(player);
            return true;
        }

        if (!player.hasPermission("crackfall.admin")) {
            messages.send(player, "command.need-admin");
            return true;
        }

        switch (sub) {
            case "create" -> {
                if (args.length != 2) {
                    messages.send(player, "command.create-usage");
                } else {
                    arenas.create(player, args[1]);
                }
            }
            case "pos1" -> arenas.setPosition(player, 1);
            case "pos2" -> arenas.setPosition(player, 2);
            case "setspawn" -> arenas.setSpawn(player, args.length >= 2 ? args[1] : null);
            case "setlobby" -> arenas.setLobby(player);
            case "save" -> arenas.saveArena(player);
            case "reset" -> {
                if (args.length != 2) {
                    messages.send(player, "command.reset-usage");
                } else {
                    try {
                        arenas.reset(args[1], () -> messages.send(player, "command.reset-complete", "name", args[1]));
                    } catch (IllegalArgumentException exception) {
                        messages.send(player, "arena.unknown", "name", args[1]);
                    }
                }
            }
            case "start" -> game.requestStart(player);
            default -> sendUsage(player);
        }
        return true;
    }

    private void sendUsage(Player player) {
        if (player.hasPermission("crackfall.admin")) {
            messages.send(player, "command.usage.admin");
        } else {
            messages.send(player, "command.usage.player");
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            List<String> options = new ArrayList<>();
            if (sender.hasPermission("crackfall.admin")) {
                options.addAll(ADMIN_COMMANDS);
            }
            options.addAll(PLAYER_COMMANDS);
            return filter(options, args[0]);
        }
        if (args.length == 2
                && (args[0].equalsIgnoreCase("reset")
                        || args[0].equalsIgnoreCase("setspawn")
                        || args[0].equalsIgnoreCase("join"))) {
            return filter(new ArrayList<>(arenas.arenaNames()), args[1]);
        }
        return List.of();
    }

    private List<String> filter(List<String> options, String prefix) {
        String lower = prefix.toLowerCase();
        return options.stream()
                .filter(option -> option.toLowerCase().startsWith(lower))
                .sorted()
                .toList();
    }
}
