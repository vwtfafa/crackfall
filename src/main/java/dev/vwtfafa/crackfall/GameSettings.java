package dev.vwtfafa.crackfall;

import java.util.Locale;
import org.bukkit.Material;
import org.bukkit.entity.EntityType;
import org.bukkit.plugin.Plugin;

public record GameSettings(
        Material floorMaterial,
        Material projectileMaterial,
        EntityType hunterType,
        int hunterCount,
        int hunterDelaySeconds,
        double hunterSpeedMultiplier,
        int hunterBabyDelaySeconds,
        int hunterBabyCount,
        int hunterRespawnDelaySeconds,
        int minPlayers,
        boolean allowSolo,
        int countdownSeconds,
        int roundMaxSeconds,
        int killHeightOffset,
        int killHeightRiseSeconds,
        int iceBallsPerPlayer,
        double iceBallKnockback,
        double iceBallSpeed,
        int powerUpIntervalSeconds,
        int powerUpMaxActive,
        int lightFeetSeconds,
        int extraIceBalls,
        int knockbackResistanceSeconds,
        boolean simulatedBreaking,
        int simulatedBreakDelayTicks,
        boolean borderEnabled,
        Material borderMaterial,
        int borderHeight,
        boolean debug) {

    public static GameSettings load(Plugin plugin) {
        Material floorMaterial = material(plugin, "floor-material", Material.BRITTLE_ICE);
        Material projectileMaterial = material(plugin, "projectile", Material.ICE_BALL);
        EntityType hunterType = entityType(plugin, "hunter-type", EntityType.FROSTBITE);

        return new GameSettings(
                floorMaterial,
                projectileMaterial,
                hunterType,
                Math.max(0, plugin.getConfig().getInt("hunter-count", 2)),
                Math.max(0, plugin.getConfig().getInt("hunter-delay", 60)),
                Math.max(0.1, plugin.getConfig().getDouble("hunter-speed-multiplier", 1.05)),
                Math.max(0, plugin.getConfig().getInt("hunter-baby-delay-seconds", 150)),
                Math.max(0, plugin.getConfig().getInt("hunter-baby-count", 1)),
                Math.max(0, plugin.getConfig().getInt("hunter-respawn-delay-seconds", 5)),
                Math.max(1, plugin.getConfig().getInt("min-players", 2)),
                plugin.getConfig().getBoolean("allow-solo", false),
                Math.max(0, plugin.getConfig().getInt("countdown-seconds", 10)),
                Math.max(10, plugin.getConfig().getInt("round-max-seconds", 300)),
                Math.max(0, plugin.getConfig().getInt("kill-height-offset", 3)),
                Math.max(0, plugin.getConfig().getInt("kill-height-rise-seconds", 12)),
                Math.max(1, plugin.getConfig().getInt("ice-balls-per-player", 16)),
                Math.max(0.0, plugin.getConfig().getDouble("ice-ball-knockback", 1.25)),
                Math.max(0.1, plugin.getConfig().getDouble("ice-ball-speed", 1.6)),
                Math.max(1, plugin.getConfig().getInt("powerup-interval-seconds", 20)),
                Math.max(1, plugin.getConfig().getInt("powerup-max-active", 3)),
                Math.max(1, plugin.getConfig().getInt("light-feet-seconds", 5)),
                Math.max(1, plugin.getConfig().getInt("extra-ice-balls", 8)),
                Math.max(1, plugin.getConfig().getInt("knockback-resistance-seconds", 8)),
                plugin.getConfig().getBoolean("simulated-breaking", false),
                Math.max(1, plugin.getConfig().getInt("simulated-break-delay-ticks", 40)),
                plugin.getConfig().getBoolean("border-enabled", true),
                material(plugin, "border-material", Material.PACKED_ICE),
                Math.max(0, plugin.getConfig().getInt("border-height", 2)),
                plugin.getConfig().getBoolean("debug", false));
    }

    /** Minimum players needed to start a regular round (1 when solo practice is enabled). */
    public int requiredPlayers() {
        return allowSolo ? 1 : minPlayers;
    }

    public int huntersFor(int participants) {
        return scaledCount(hunterCount, participants);
    }

    public int babyHuntersFor(int participants) {
        return scaledCount(hunterBabyCount, participants);
    }

    private static int scaledCount(int perFourPlayers, int participants) {
        if (perFourPlayers <= 0 || participants <= 0) {
            return 0;
        }
        return Math.max(1, (int) Math.ceil(participants * perFourPlayers / 4.0));
    }

    private static Material material(Plugin plugin, String key, Material fallback) {
        String value = plugin.getConfig().getString(key);
        if (value == null || value.isBlank()) {
            return fallback;
        }
        Material material = Material.matchMaterial(value);
        if (material == null) {
            material = Material.matchMaterial(value.trim().toUpperCase(Locale.ROOT));
        }
        if (material == null) {
            plugin.getLogger().severe("Unknown " + key + " '" + value + "' in config.yml, using " + fallback);
            return fallback;
        }
        return material;
    }

    private static EntityType entityType(Plugin plugin, String key, EntityType fallback) {
        String value = plugin.getConfig().getString(key);
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return EntityType.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            plugin.getLogger().severe("Unknown " + key + " '" + value + "' in config.yml, using " + fallback);
            return fallback;
        }
    }
}
