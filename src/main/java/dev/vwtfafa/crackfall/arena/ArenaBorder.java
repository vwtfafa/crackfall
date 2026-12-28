package dev.vwtfafa.crackfall.arena;

import dev.vwtfafa.crackfall.GameSettings;
import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

/**
 * Temporary border (Borde) around the top arena platform. The blocks are placed just outside the
 * arena footprint so the whole floor stays usable, and are restored after the round.
 */
public final class ArenaBorder {
    private final Plugin plugin;
    private final Map<String, String> placed = new LinkedHashMap<>();

    public ArenaBorder(Plugin plugin) {
        this.plugin = plugin;
    }

    public void place(Arena arena, GameSettings settings) {
        clear();
        if (!settings.borderEnabled() || settings.borderHeight() <= 0) {
            return;
        }
        Material material = settings.borderMaterial();
        if (material.isAir()) {
            return;
        }
        World world = Bukkit.getWorld(arena.worldName());
        if (world == null) {
            return;
        }

        BlockData borderData;
        try {
            borderData = material.createBlockData();
        } catch (IllegalArgumentException exception) {
            plugin.getLogger()
                    .warning("Could not create border block data for " + material + ": " + exception.getMessage());
            return;
        }

        for (int y = arena.maxY() + 1; y <= arena.maxY() + settings.borderHeight(); y++) {
            for (int x = arena.minX() - 1; x <= arena.maxX() + 1; x++) {
                for (int z = arena.minZ() - 1; z <= arena.maxZ() + 1; z++) {
                    boolean insideFootprint =
                            x >= arena.minX() && x <= arena.maxX() && z >= arena.minZ() && z <= arena.maxZ();
                    if (insideFootprint) {
                        continue;
                    }
                    Block block = world.getBlockAt(x, y, z);
                    if (!block.getType().isAir()) {
                        continue;
                    }
                    placed.put(
                            key(world.getName(), x, y, z), block.getBlockData().getAsString());
                    block.setBlockData(borderData, false);
                }
            }
        }
        saveState();
    }

    public void clear() {
        if (!placed.isEmpty()) {
            for (Map.Entry<String, String> entry : placed.entrySet()) {
                String[] parts = entry.getKey().split(":", 4);
                if (parts.length != 4) {
                    continue;
                }
                World world = Bukkit.getWorld(parts[0]);
                if (world == null) {
                    continue;
                }
                try {
                    int x = Integer.parseInt(parts[1]);
                    int y = Integer.parseInt(parts[2]);
                    int z = Integer.parseInt(parts[3]);
                    BlockData original = Bukkit.createBlockData(entry.getValue());
                    world.getBlockAt(x, y, z).setBlockData(original, false);
                } catch (IllegalArgumentException exception) {
                    plugin.getLogger()
                            .warning(
                                    "Could not restore border block " + entry.getKey() + ": " + exception.getMessage());
                }
            }
            placed.clear();
        }
        deleteState();
    }

    /** Restores border blocks left behind by a previous crash or unclean shutdown. */
    public void restoreLeftovers() {
        File file = stateFile();
        if (!file.exists()) {
            return;
        }
        YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection section = config.getConfigurationSection("blocks");
        if (section != null) {
            for (Map.Entry<String, Object> entry : section.getValues(false).entrySet()) {
                if (entry.getValue() == null) {
                    continue;
                }
                String[] parts = entry.getKey().split(":", 4);
                if (parts.length != 4) {
                    continue;
                }
                World world = Bukkit.getWorld(parts[0]);
                if (world == null) {
                    continue;
                }
                try {
                    int x = Integer.parseInt(parts[1]);
                    int y = Integer.parseInt(parts[2]);
                    int z = Integer.parseInt(parts[3]);
                    BlockData original = Bukkit.createBlockData(entry.getValue().toString());
                    Block block = world.getBlockAt(x, y, z);
                    if (!block.getType().isAir()) {
                        block.setBlockData(original, false);
                    }
                } catch (IllegalArgumentException exception) {
                    plugin.getLogger()
                            .warning("Could not restore leftover border block " + entry.getKey() + ": "
                                    + exception.getMessage());
                }
            }
            plugin.getLogger().info("Restored leftover arena border block(s)");
        }
        deleteState();
    }

    private void saveState() {
        if (placed.isEmpty()) {
            deleteState();
            return;
        }
        YamlConfiguration config = new YamlConfiguration();
        ConfigurationSection section = config.createSection("blocks");
        for (Map.Entry<String, String> entry : placed.entrySet()) {
            section.set(entry.getKey(), entry.getValue());
        }
        try {
            File folder = plugin.getDataFolder();
            if (!folder.exists() && !folder.mkdirs()) {
                plugin.getLogger().warning("Could not create plugin data folder " + folder);
            }
            config.save(stateFile());
        } catch (IOException exception) {
            plugin.getLogger().severe("Could not save border-state.yml: " + exception.getMessage());
        }
    }

    private void deleteState() {
        File file = stateFile();
        if (file.exists() && !file.delete()) {
            plugin.getLogger().warning("Could not delete " + file);
        }
    }

    private File stateFile() {
        return new File(plugin.getDataFolder(), "border-state.yml");
    }

    private static String key(String world, int x, int y, int z) {
        return world + ":" + x + ":" + y + ":" + z;
    }
}
