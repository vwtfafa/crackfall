package dev.vwtfafa.crackfall.arena;

import java.io.File;
import java.io.IOException;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;

public final class ArenaManager {
    private final Plugin plugin;
    private final ArenaResetter resetter;
    private final Map<String, Arena> arenas = new HashMap<>();
    private final Map<String, Map<String, String>> snapshots = new HashMap<>();
    private final Map<UUID, Location> firstPositions = new HashMap<>();
    private final Map<UUID, Location> secondPositions = new HashMap<>();
    private final Map<UUID, Location> pendingSpawns = new HashMap<>();
    private final Map<UUID, String> pendingNames = new HashMap<>();
    private @Nullable Location lobby;

    public ArenaManager(Plugin plugin, ArenaResetter resetter) {
        this.plugin = plugin;
        this.resetter = resetter;
    }

    public void create(Player player, String name) {
        if (arenas.containsKey(name)) {
            player.sendMessage(
                    "Arena '" + name + "' already exists. Use /crackfall setspawn " + name + " to move its spawn.");
            return;
        }
        pendingNames.put(player.getUniqueId(), name);
        firstPositions.remove(player.getUniqueId());
        secondPositions.remove(player.getUniqueId());
        pendingSpawns.remove(player.getUniqueId());
        player.sendMessage("Arena '" + name
                + "' created for selection. Use /crackfall pos1, pos2 and optionally setspawn, then save.");
    }

    public void setPosition(Player player, int position) {
        String name = pendingNames.get(player.getUniqueId());
        if (name == null) {
            player.sendMessage("Run /crackfall create <name> first.");
            return;
        }

        Location location = player.getLocation();
        if (position == 1) {
            firstPositions.put(player.getUniqueId(), location.clone());
        } else {
            secondPositions.put(player.getUniqueId(), location.clone());
        }
        player.sendMessage("Position " + position + " set to " + location.getBlockX() + ", " + location.getBlockY()
                + ", " + location.getBlockZ());
    }

    public void setSpawn(Player player, @Nullable String arenaName) {
        Location location = player.getLocation().clone();
        if (arenaName == null) {
            String pending = pendingNames.get(player.getUniqueId());
            if (pending == null) {
                player.sendMessage("Usage: /crackfall setspawn <arena>");
                return;
            }
            pendingSpawns.put(player.getUniqueId(), location);
            player.sendMessage("Spawn for arena '" + pending + "' set.");
            return;
        }

        Arena arena = arenas.get(arenaName);
        if (arena == null) {
            player.sendMessage("Unknown arena '" + arenaName + "'.");
            return;
        }
        arenas.put(arenaName, arena.withSpawn(location));
        save();
        player.sendMessage("Spawn for arena '" + arenaName + "' moved.");
    }

    public void setLobby(Player player) {
        lobby = player.getLocation().clone();
        save();
        player.sendMessage(
                "CrackFall lobby set to " + lobby.getBlockX() + ", " + lobby.getBlockY() + ", " + lobby.getBlockZ());
    }

    public @Nullable Location getLobby() {
        return lobby == null ? null : lobby.clone();
    }

    public boolean saveArena(Player player) {
        UUID id = player.getUniqueId();
        String name = pendingNames.get(id);
        Location first = firstPositions.get(id);
        Location second = secondPositions.get(id);
        if (name == null || first == null || second == null) {
            player.sendMessage("You need to create an arena and set both positions.");
            return false;
        }
        if (first.getWorld() == null
                || second.getWorld() == null
                || !first.getWorld().equals(second.getWorld())) {
            player.sendMessage("Both positions must be in the same world.");
            return false;
        }

        int minX = Math.min(first.getBlockX(), second.getBlockX());
        int minY = Math.min(first.getBlockY(), second.getBlockY());
        int minZ = Math.min(first.getBlockZ(), second.getBlockZ());
        int maxX = Math.max(first.getBlockX(), second.getBlockX());
        int maxY = Math.max(first.getBlockY(), second.getBlockY());
        int maxZ = Math.max(first.getBlockZ(), second.getBlockZ());

        long volume = (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
        int maximumBlocks = plugin.getConfig().getInt("maximum-arena-blocks", 1_000_000);
        if (volume > maximumBlocks) {
            player.sendMessage("Arena is too large: " + volume + " blocks (maximum " + maximumBlocks + ").");
            return false;
        }

        World world = first.getWorld();
        Location spawn = pendingSpawns.get(id);
        if (spawn == null || spawn.getWorld() == null || !spawn.getWorld().equals(world)) {
            spawn = null;
        }
        Arena arena = new Arena(name, world.getName(), minX, minY, minZ, maxX, maxY, maxZ, spawn);
        Map<String, String> snapshot = new HashMap<>();
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    snapshot.put(
                            world.getName() + ":" + x + ":" + y + ":" + z,
                            world.getBlockAt(x, y, z).getBlockData().getAsString());
                }
            }
        }

        arenas.put(name, arena);
        snapshots.put(name, snapshot);
        pendingNames.remove(id);
        firstPositions.remove(id);
        secondPositions.remove(id);
        pendingSpawns.remove(id);
        save();
        player.sendMessage("Saved arena '" + name + "' with " + snapshot.size() + " blocks.");
        return true;
    }

    public void reset(String name, Runnable onComplete) {
        Arena arena = arenas.get(name);
        if (arena == null) {
            throw new IllegalArgumentException("Unknown arena: " + name);
        }

        Map<String, String> snapshot = snapshots.get(name);
        if (snapshot == null) {
            snapshot = loadSnapshot(arena);
            snapshots.put(name, snapshot);
        }
        resetter.reset(arena, snapshot, onComplete);
    }

    public void load() {
        File file = arenasFile();
        if (!file.exists()) {
            return;
        }

        YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        Location loadedLobby = config.getLocation("lobby");
        if (loadedLobby != null) {
            lobby = loadedLobby;
        }
        ConfigurationSection section = config.getConfigurationSection("arenas");
        if (section == null) {
            return;
        }

        for (String name : section.getKeys(false)) {
            ConfigurationSection arenaSection = section.getConfigurationSection(name);
            if (arenaSection == null) {
                continue;
            }

            Location spawn = arenaSection.getLocation("spawn");
            Arena arena = new Arena(
                    name,
                    arenaSection.getString("world", ""),
                    arenaSection.getInt("min-x"),
                    arenaSection.getInt("min-y"),
                    arenaSection.getInt("min-z"),
                    arenaSection.getInt("max-x"),
                    arenaSection.getInt("max-y"),
                    arenaSection.getInt("max-z"),
                    spawn);
            arenas.put(name, arena);
            snapshots.put(name, loadSnapshot(arena));
        }
        plugin.getLogger().info("Loaded " + arenas.size() + " CrackFall arena(s)");
    }

    public void save() {
        YamlConfiguration config = new YamlConfiguration();
        if (lobby != null) {
            config.set("lobby", lobby);
        }

        for (Arena arena : arenas.values()) {
            String path = "arenas." + arena.name();
            config.set(path + ".world", arena.worldName());
            config.set(path + ".min-x", arena.minX());
            config.set(path + ".min-y", arena.minY());
            config.set(path + ".min-z", arena.minZ());
            config.set(path + ".max-x", arena.maxX());
            config.set(path + ".max-y", arena.maxY());
            config.set(path + ".max-z", arena.maxZ());
            if (arena.spawn() != null) {
                config.set(path + ".spawn", arena.spawn());
            }

            Map<String, String> snapshot = snapshots.get(arena.name());
            if (snapshot != null) {
                config.set(path + ".snapshot", snapshot);
            }
        }

        try {
            File folder = plugin.getDataFolder();
            if (!folder.exists() && !folder.mkdirs()) {
                plugin.getLogger().warning("Could not create plugin data folder " + folder);
            }
            config.save(arenasFile());
        } catch (IOException exception) {
            plugin.getLogger().severe("Could not save arenas.yml: " + exception.getMessage());
        }
    }

    private Map<String, String> loadSnapshot(Arena arena) {
        File file = arenasFile();
        if (file.exists()) {
            YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
            ConfigurationSection section = config.getConfigurationSection("arenas." + arena.name());
            if (section != null) {
                ConfigurationSection snapshotSection = section.getConfigurationSection("snapshot");
                if (snapshotSection != null) {
                    Map<String, String> snapshot = new HashMap<>();
                    for (Map.Entry<String, Object> entry :
                            snapshotSection.getValues(false).entrySet()) {
                        if (entry.getValue() != null) {
                            snapshot.put(entry.getKey(), entry.getValue().toString());
                        }
                    }
                    if (!snapshot.isEmpty()) {
                        return snapshot;
                    }
                }
            }
        }
        return rebuildSnapshot(arena);
    }

    private Map<String, String> rebuildSnapshot(Arena arena) {
        Map<String, String> snapshot = new HashMap<>();
        World world = Bukkit.getWorld(arena.worldName());
        if (world == null) {
            return snapshot;
        }

        for (int x = arena.minX(); x <= arena.maxX(); x++) {
            for (int y = arena.minY(); y <= arena.maxY(); y++) {
                for (int z = arena.minZ(); z <= arena.maxZ(); z++) {
                    snapshot.put(
                            arena.worldName() + ":" + x + ":" + y + ":" + z,
                            world.getBlockAt(x, y, z).getBlockData().getAsString());
                }
            }
        }
        return snapshot;
    }

    private File arenasFile() {
        return new File(plugin.getDataFolder(), "arenas.yml");
    }

    public Collection<String> arenaNames() {
        return arenas.keySet();
    }

    public @Nullable Arena getArena(String name) {
        return arenas.get(name);
    }

    public @Nullable BlockData originalBlockData(Arena arena, int x, int y, int z) {
        Map<String, String> snapshot = snapshots.get(arena.name());
        if (snapshot == null) {
            return null;
        }
        String value = snapshot.get(arena.worldName() + ":" + x + ":" + y + ":" + z);
        if (value == null) {
            return null;
        }
        try {
            return Bukkit.createBlockData(value);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}
