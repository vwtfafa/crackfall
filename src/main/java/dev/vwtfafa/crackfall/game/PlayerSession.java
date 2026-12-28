package dev.vwtfafa.crackfall.game;

import java.util.HashMap;
import java.util.Map;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public record PlayerSession(
        Location location,
        GameMode gameMode,
        Map<Integer, ItemStack> inventory,
        double health,
        int foodLevel,
        float saturation,
        float exp,
        int level,
        int fireTicks) {

    public static PlayerSession capture(Player player) {
        Map<Integer, ItemStack> savedInventory = new HashMap<>();
        ItemStack[] contents = player.getInventory().getContents();
        for (int i = 0; i < contents.length; i++) {
            ItemStack item = contents[i];
            if (item != null && !item.getType().isAir()) {
                savedInventory.put(i, item.clone());
            }
        }
        return new PlayerSession(
                player.getLocation().clone(),
                player.getGameMode(),
                savedInventory,
                player.getHealth(),
                player.getFoodLevel(),
                player.getSaturation(),
                player.getExp(),
                player.getLevel(),
                player.getFireTicks());
    }

    public void restore(Player player) {
        if (location.getWorld() == null) {
            return;
        }
        player.setGameMode(gameMode);
        player.teleport(location);
        player.getInventory().clear();
        int length = Math.max(41, player.getInventory().getContents().length);
        ItemStack[] contents = new ItemStack[length];
        for (Map.Entry<Integer, ItemStack> entry : inventory.entrySet()) {
            if (entry.getKey() >= 0 && entry.getKey() < contents.length) {
                contents[entry.getKey()] = entry.getValue().clone();
            }
        }
        player.getInventory().setContents(contents);
        player.clearActivePotionEffects();
        player.setFireTicks(Math.max(0, fireTicks));
        player.setFallDistance(0.0f);
        player.setFoodLevel(foodLevel);
        player.setSaturation(saturation);
        player.setExp(exp);
        player.setLevel(level);
        var maxHealth = player.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH);
        double maximum = maxHealth == null ? 20.0 : maxHealth.getValue();
        player.setHealth(Math.max(1.0, Math.min(health, maximum)));
    }

    public void store(ConfigurationSection section) {
        section.set("location", location);
        section.set("game-mode", gameMode.name());
        section.set("health", health);
        section.set("food-level", foodLevel);
        section.set("saturation", saturation);
        section.set("exp", exp);
        section.set("level", level);
        section.set("fire-ticks", fireTicks);
        for (Map.Entry<Integer, ItemStack> entry : inventory.entrySet()) {
            section.set("inventory." + entry.getKey(), entry.getValue());
        }
    }

    public static PlayerSession load(ConfigurationSection section) {
        Location location = section.getLocation("location");
        if (location == null || location.getWorld() == null) {
            return null;
        }
        GameMode gameMode;
        try {
            gameMode = GameMode.valueOf(section.getString("game-mode", "SURVIVAL"));
        } catch (IllegalArgumentException exception) {
            gameMode = GameMode.SURVIVAL;
        }
        Map<Integer, ItemStack> inventory = new HashMap<>();
        ConfigurationSection inventorySection = section.getConfigurationSection("inventory");
        if (inventorySection != null) {
            for (String key : inventorySection.getKeys(false)) {
                try {
                    int slot = Integer.parseInt(key);
                    ItemStack item = inventorySection.getItemStack(key);
                    if (item != null) {
                        inventory.put(slot, item);
                    }
                } catch (NumberFormatException ignored) {
                    // Ignore malformed slot keys.
                }
            }
        }
        return new PlayerSession(
                location,
                gameMode,
                inventory,
                Math.max(1.0, section.getDouble("health", 20.0)),
                section.getInt("food-level", 20),
                (float) section.getDouble("saturation", 5.0),
                (float) section.getDouble("exp", 0.0),
                section.getInt("level", 0),
                section.getInt("fire-ticks", 0));
    }
}
