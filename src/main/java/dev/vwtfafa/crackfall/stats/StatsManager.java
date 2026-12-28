package dev.vwtfafa.crackfall.stats;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

/** Persists per-player CrackFall statistics and medals in stats.yml. */
public final class StatsManager {
    public enum Category {
        WINS("wins"),
        ELIMINATIONS("eliminations"),
        SURVIVAL("survival"),
        THROWS("throws"),
        HITS("hits");

        private final String key;

        Category(String key) {
            this.key = key;
        }

        public String key() {
            return key;
        }

        public static Category fromKey(String input) {
            String lower = input.toLowerCase(Locale.ROOT);
            for (Category category : values()) {
                if (category.key.equals(lower)) {
                    return category;
                }
            }
            return null;
        }
    }

    public record PlayerStats(
            String name,
            int rounds,
            int wins,
            int eliminations,
            long survivalSeconds,
            long bestSurvivalSeconds,
            int throwsCount,
            int hits,
            Map<String, Integer> medals) {

        public long value(Category category) {
            return switch (category) {
                case WINS -> wins;
                case ELIMINATIONS -> eliminations;
                case SURVIVAL -> bestSurvivalSeconds;
                case THROWS -> throwsCount;
                case HITS -> hits;
            };
        }
    }

    private static final class MutableStats {
        private String name;
        private int rounds;
        private int wins;
        private int eliminations;
        private long survivalSeconds;
        private long bestSurvivalSeconds;
        private int throwsCount;
        private int hits;
        private final Map<String, Integer> medals = new LinkedHashMap<>();

        private MutableStats(String name) {
            this.name = name;
        }

        private long value(Category category) {
            return switch (category) {
                case WINS -> wins;
                case ELIMINATIONS -> eliminations;
                case SURVIVAL -> bestSurvivalSeconds;
                case THROWS -> throwsCount;
                case HITS -> hits;
            };
        }

        private PlayerStats snapshot() {
            return new PlayerStats(
                    name,
                    rounds,
                    wins,
                    eliminations,
                    survivalSeconds,
                    bestSurvivalSeconds,
                    throwsCount,
                    hits,
                    Map.copyOf(medals));
        }
    }

    private final Plugin plugin;
    private final File file;
    private final Map<UUID, MutableStats> players = new HashMap<>();
    private boolean dirty;

    public StatsManager(Plugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "stats.yml");
        load();
    }

    public PlayerStats get(UUID uuid) {
        MutableStats stats = players.get(uuid);
        return stats == null ? null : stats.snapshot();
    }

    public UUID findByName(String name) {
        for (Map.Entry<UUID, MutableStats> entry : players.entrySet()) {
            if (entry.getValue().name.equalsIgnoreCase(name)) {
                return entry.getKey();
            }
        }
        return null;
    }

    public void addRound(UUID uuid, String name, boolean win, long survivalSeconds) {
        MutableStats stats = stats(uuid, name);
        stats.rounds++;
        if (win) {
            stats.wins++;
        }
        stats.survivalSeconds += Math.max(0L, survivalSeconds);
        stats.bestSurvivalSeconds = Math.max(stats.bestSurvivalSeconds, Math.max(0L, survivalSeconds));
        dirty = true;
    }

    public void addThrow(UUID uuid, String name) {
        stats(uuid, name).throwsCount++;
        dirty = true;
    }

    public void addHit(UUID uuid, String name) {
        stats(uuid, name).hits++;
        dirty = true;
    }

    public void addElimination(UUID uuid, String name) {
        stats(uuid, name).eliminations++;
        dirty = true;
    }

    public void addMedal(UUID uuid, String name, String medalKey) {
        MutableStats stats = stats(uuid, name);
        stats.medals.merge(medalKey, 1, Integer::sum);
        dirty = true;
    }

    public List<PlayerStats> top(Category category, int limit) {
        List<MutableStats> sorted = new ArrayList<>(players.values());
        sorted.removeIf(stats -> stats.value(category) <= 0);
        sorted.sort(Comparator.comparingLong((MutableStats stats) -> stats.value(category))
                .reversed()
                .thenComparing(stats -> stats.name, String.CASE_INSENSITIVE_ORDER));
        List<PlayerStats> result = new ArrayList<>();
        for (MutableStats stats : sorted) {
            if (result.size() >= limit) {
                break;
            }
            result.add(stats.snapshot());
        }
        return result;
    }

    private MutableStats stats(UUID uuid, String name) {
        MutableStats stats = players.get(uuid);
        if (stats == null) {
            stats = new MutableStats(name);
            players.put(uuid, stats);
        } else if (name != null && !name.isBlank()) {
            stats.name = name;
        }
        return stats;
    }

    private void load() {
        if (!file.exists()) {
            return;
        }
        YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        for (String key : config.getKeys(false)) {
            ConfigurationSection section = config.getConfigurationSection(key);
            if (section == null) {
                continue;
            }
            try {
                UUID uuid = UUID.fromString(key);
                MutableStats stats = new MutableStats(section.getString("name", key));
                stats.rounds = section.getInt("rounds");
                stats.wins = section.getInt("wins");
                stats.eliminations = section.getInt("eliminations");
                stats.survivalSeconds = section.getLong("survival-seconds");
                stats.bestSurvivalSeconds = section.getLong("best-survival-seconds");
                stats.throwsCount = section.getInt("throws");
                stats.hits = section.getInt("hits");
                ConfigurationSection medals = section.getConfigurationSection("medals");
                if (medals != null) {
                    for (String medalKey : medals.getKeys(false)) {
                        int count = medals.getInt(medalKey);
                        if (count > 0) {
                            stats.medals.put(medalKey, count);
                        }
                    }
                }
                players.put(uuid, stats);
            } catch (IllegalArgumentException exception) {
                plugin.getLogger().warning("Ignoring invalid CrackFall stats key: " + key);
            }
        }
    }

    public void saveIfDirty() {
        if (!dirty) {
            return;
        }
        save();
    }

    public void save() {
        YamlConfiguration config = new YamlConfiguration();
        for (Map.Entry<UUID, MutableStats> entry : players.entrySet()) {
            MutableStats stats = entry.getValue();
            String key = entry.getKey().toString();
            ConfigurationSection section = config.createSection(key);
            section.set("name", stats.name);
            section.set("rounds", stats.rounds);
            section.set("wins", stats.wins);
            section.set("eliminations", stats.eliminations);
            section.set("survival-seconds", stats.survivalSeconds);
            section.set("best-survival-seconds", stats.bestSurvivalSeconds);
            section.set("throws", stats.throwsCount);
            section.set("hits", stats.hits);
            for (Map.Entry<String, Integer> medal : stats.medals.entrySet()) {
                section.set("medals." + medal.getKey(), medal.getValue());
            }
        }
        try {
            File folder = plugin.getDataFolder();
            if (!folder.exists() && !folder.mkdirs()) {
                plugin.getLogger().warning("Could not create plugin data folder " + folder);
            }
            config.save(file);
            dirty = false;
        } catch (IOException exception) {
            plugin.getLogger().severe("Could not save stats.yml: " + exception.getMessage());
        }
    }
}
