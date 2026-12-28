package dev.vwtfafa.crackfall.command;

import dev.vwtfafa.crackfall.Messages;
import dev.vwtfafa.crackfall.arena.ArenaManager;
import dev.vwtfafa.crackfall.game.Game;
import dev.vwtfafa.crackfall.stats.StatsManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

public final class CrackFallCommand implements TabExecutor {
    private static final List<String> ADMIN_COMMANDS =
            List.of("create", "pos1", "pos2", "setspawn", "setlobby", "save", "reset", "start", "stop", "status");
    private static final List<String> PLAYER_COMMANDS = List.of("join", "leave", "spectate", "list", "stats", "top");
    private static final List<String> TOP_CATEGORIES = List.of("wins", "eliminations", "survival", "throws", "hits");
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
        if (args.length == 0) {
            sendUsage(sender);
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("join") || sub.equals("leave") || sub.equals("spectate")) {
            if (!(sender instanceof Player player)) {
                messages.send(sender, "command.only-players");
                return true;
            }
            switch (sub) {
                case "join" -> game.join(player, args.length >= 2 ? args[1] : null);
                case "leave" -> game.leave(player);
                case "spectate" -> game.spectate(player, args.length >= 2 ? args[1] : null);
                default -> {
                    // unreachable
                }
            }
            return true;
        }
        if (sub.equals("list")) {
            game.listParticipants(sender);
            return true;
        }
        if (sub.equals("stats")) {
            handleStats(sender, args);
            return true;
        }
        if (sub.equals("top")) {
            handleTop(sender, args);
            return true;
        }

        if (!sender.hasPermission("crackfall.admin")) {
            messages.send(sender, "command.need-admin");
            return true;
        }

        switch (sub) {
            case "status" -> game.sendStatus(sender);
            case "stop" -> game.stopGame(sender);
            case "create", "pos1", "pos2", "setspawn", "setlobby", "save", "reset", "start" -> {
                if (!(sender instanceof Player player)) {
                    messages.send(sender, "command.only-players");
                    return true;
                }
                handleAdminPlayer(player, sub, args);
            }
            default -> sendUsage(sender);
        }
        return true;
    }

    private void handleAdminPlayer(Player player, String sub, String[] args) {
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
    }

    private void handleStats(CommandSender sender, String[] args) {
        UUID targetUuid;
        if (args.length >= 2) {
            if (args.length > 2) {
                messages.send(sender, "command.stats-usage");
                return;
            }
            Player online = Bukkit.getPlayerExact(args[1]);
            targetUuid = online != null ? online.getUniqueId() : game.stats().findByName(args[1]);
            if (targetUuid == null) {
                messages.send(sender, "command.stats-unknown", "player", args[1]);
                return;
            }
        } else if (sender instanceof Player player) {
            targetUuid = player.getUniqueId();
        } else {
            messages.send(sender, "command.stats-usage");
            return;
        }
        StatsManager.PlayerStats stats = game.stats().get(targetUuid);
        if (stats == null) {
            String name = args.length >= 2 ? args[1] : sender.getName();
            messages.send(sender, "command.stats-unknown", "player", name);
            return;
        }
        messages.send(sender, "command.stats-header", "player", stats.name());
        messages.send(
                sender,
                "command.stats-line",
                "rounds",
                String.valueOf(stats.rounds()),
                "wins",
                String.valueOf(stats.wins()),
                "eliminations",
                String.valueOf(stats.eliminations()),
                "throws",
                String.valueOf(stats.throwsCount()),
                "hits",
                String.valueOf(stats.hits()),
                "survival",
                Game.formatDuration(stats.bestSurvivalSeconds()));
        if (stats.medals().isEmpty()) {
            messages.send(sender, "command.stats-no-medals");
            return;
        }
        Component medalList = Component.empty();
        boolean first = true;
        for (Map.Entry<String, Integer> entry : stats.medals().entrySet()) {
            if (!first) {
                medalList = medalList.append(Component.text(", ", NamedTextColor.DARK_GRAY));
            }
            first = false;
            medalList = medalList
                    .append(messages.get("medals." + entry.getKey()))
                    .append(Component.text(" x" + entry.getValue(), NamedTextColor.GRAY));
        }
        sender.sendMessage(messages.chatWithComponent("command.stats-medals", "medals", medalList));
    }

    private void handleTop(CommandSender sender, String[] args) {
        if (args.length > 2) {
            messages.send(sender, "command.top-usage");
            return;
        }
        StatsManager.Category category = StatsManager.Category.WINS;
        if (args.length == 2) {
            category = StatsManager.Category.fromKey(args[1]);
            if (category == null) {
                messages.send(sender, "command.top-usage");
                return;
            }
        }
        List<StatsManager.PlayerStats> top = game.stats().top(category, 10);
        if (top.isEmpty()) {
            messages.send(sender, "command.top-empty");
            return;
        }
        messages.send(
                sender, "command.top-header", "category", messages.plain("command.top-category." + category.key()));
        int rank = 1;
        for (StatsManager.PlayerStats stats : top) {
            String value = category == StatsManager.Category.SURVIVAL
                    ? Game.formatDuration(stats.bestSurvivalSeconds())
                    : String.valueOf(stats.value(category));
            messages.send(
                    sender,
                    "command.top-entry",
                    "rank",
                    String.valueOf(rank++),
                    "player",
                    stats.name(),
                    "value",
                    value);
        }
    }

    private void sendUsage(CommandSender sender) {
        if (sender.hasPermission("crackfall.admin")) {
            messages.send(sender, "command.usage.admin");
        } else {
            messages.send(sender, "command.usage.player");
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
        if (args.length == 2 && args[0].equalsIgnoreCase("spectate")) {
            List<String> names = new ArrayList<>();
            for (Player alive : game.onlineAlivePlayers()) {
                names.add(alive.getName());
            }
            return filter(names, args[1]);
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("stats")) {
            List<String> names = new ArrayList<>();
            for (Player online : Bukkit.getOnlinePlayers()) {
                names.add(online.getName());
            }
            return filter(names, args[1]);
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("top")) {
            return filter(TOP_CATEGORIES, args[1]);
        }
        return List.of();
    }

    private List<String> filter(List<String> options, String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        return options.stream()
                .filter(option -> option.toLowerCase(Locale.ROOT).startsWith(lower))
                .sorted()
                .toList();
    }
}
