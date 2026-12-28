package dev.vwtfafa.crackfall.game;

import dev.vwtfafa.crackfall.GameSettings;
import dev.vwtfafa.crackfall.arena.Arena;
import dev.vwtfafa.crackfall.arena.ArenaManager;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

public final class PowerUpManager implements Listener {
    public enum Type {
        EXTRA_ICE_BALLS,
        LEATHER_ARMOR,
        LIGHT_FEET
    }

    private final Plugin plugin;
    private final Game game;
    private final ArenaManager arenas;
    private final GameSettings settings;
    private final Random random = new Random();
    private final NamespacedKey powerUpKey;
    private final Set<UUID> activeItems = new HashSet<>();
    private final Map<UUID, Long> lightFeetUntil = new HashMap<>();
    private long nextSpawnTick;

    public PowerUpManager(Plugin plugin, Game game, ArenaManager arenas, GameSettings settings) {
        this.plugin = plugin;
        this.game = game;
        this.arenas = arenas;
        this.settings = settings;
        this.powerUpKey = new NamespacedKey(plugin, "powerup");
    }

    public void start(Arena arena) {
        stop();
        nextSpawnTick = settings.powerUpIntervalSeconds() * 20L;
    }

    public void stop() {
        for (UUID uuid : new ArrayList<>(activeItems)) {
            Entity entity = Bukkit.getEntity(uuid);
            if (entity != null) {
                entity.remove();
            }
        }
        activeItems.clear();
        lightFeetUntil.clear();
    }

    public void tick(long elapsedTicks, Arena arena, Set<UUID> alivePlayers) {
        restoreLightFeet(arena, alivePlayers);

        if (elapsedTicks < nextSpawnTick) {
            return;
        }
        nextSpawnTick = elapsedTicks + settings.powerUpIntervalSeconds() * 20L;
        activeItems.removeIf(uuid -> {
            Entity entity = Bukkit.getEntity(uuid);
            return entity == null || !entity.isValid();
        });
        if (activeItems.size() < settings.powerUpMaxActive()) {
            spawnPowerUp(arena);
        }
    }

    private void restoreLightFeet(Arena arena, Set<UUID> alivePlayers) {
        long now = System.currentTimeMillis();
        lightFeetUntil.entrySet().removeIf(entry -> entry.getValue() <= now);
        for (UUID uuid : new HashSet<>(lightFeetUntil.keySet())) {
            if (!alivePlayers.contains(uuid)) {
                continue;
            }
            Player player = Bukkit.getPlayer(uuid);
            if (player == null || !player.isOnline()) {
                continue;
            }
            Block block = player.getLocation().getBlock().getRelative(BlockFace.DOWN);
            if (!block.getType().isAir()) {
                continue;
            }
            if (!arena.containsBlock(block.getX(), block.getY(), block.getZ())) {
                continue;
            }
            BlockData original = arenas.originalBlockData(arena, block.getX(), block.getY(), block.getZ());
            if (original == null || original.getMaterial() != settings.floorMaterial()) {
                continue;
            }
            block.setBlockData(settings.floorMaterial().createBlockData(), false);
        }
    }

    private void spawnPowerUp(Arena arena) {
        World world = Bukkit.getWorld(arena.worldName());
        if (world == null) {
            return;
        }
        for (int attempt = 0; attempt < 40; attempt++) {
            int x = arena.minX() + random.nextInt(arena.maxX() - arena.minX() + 1);
            int z = arena.minZ() + random.nextInt(arena.maxZ() - arena.minZ() + 1);
            for (int y = arena.maxY(); y >= arena.minY(); y--) {
                Block block = world.getBlockAt(x, y, z);
                if (block.getType() != settings.floorMaterial()) {
                    continue;
                }
                Location location = new Location(world, x + 0.5, y + 1.1, z + 0.5);
                Type type = Type.values()[random.nextInt(Type.values().length)];
                Item entity = world.dropItem(location, createItem(type));
                entity.setPickupDelay(0);
                entity.getPersistentDataContainer().set(powerUpKey, PersistentDataType.STRING, type.name());
                activeItems.add(entity.getUniqueId());
                return;
            }
        }
        plugin.getLogger().fine("No free floor block found for a CrackFall power-up in " + arena.name());
    }

    private ItemStack createItem(Type type) {
        ItemStack stack = switch (type) {
            case EXTRA_ICE_BALLS -> new ItemStack(settings.projectileMaterial(), settings.extraIceBalls());
            case LEATHER_ARMOR -> new ItemStack(Material.LEATHER_CHESTPLATE);
            case LIGHT_FEET -> new ItemStack(Material.FEATHER);
        };
        ItemMeta meta = stack.getItemMeta();
        meta.getPersistentDataContainer().set(powerUpKey, PersistentDataType.STRING, type.name());
        meta.displayName(net.kyori.adventure.text.Component.text(powerUpName(type))
                .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
        stack.setItemMeta(meta);
        return stack;
    }

    private String powerUpName(Type type) {
        return switch (type) {
            case EXTRA_ICE_BALLS -> "Extra Ice Balls";
            case LEATHER_ARMOR -> "Leather Armor";
            case LIGHT_FEET -> "Light Feet";
        };
    }

    @EventHandler
    public void onPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        if (!game.isAlive(player)) {
            return;
        }
        ItemStack stack = event.getItem().getItemStack();
        ItemMeta meta = stack.getItemMeta();
        String value = meta.getPersistentDataContainer().get(powerUpKey, PersistentDataType.STRING);
        if (value == null) {
            return;
        }
        Type type;
        try {
            type = Type.valueOf(value);
        } catch (IllegalArgumentException exception) {
            return;
        }
        event.setCancelled(true);
        event.getItem().remove();
        activeItems.remove(event.getItem().getUniqueId());
        apply(player, type);
    }

    private void apply(Player player, Type type) {
        switch (type) {
            case EXTRA_ICE_BALLS -> {
                Map<Integer, ItemStack> leftover = player.getInventory()
                        .addItem(new ItemStack(settings.projectileMaterial(), settings.extraIceBalls()));
                for (ItemStack item : leftover.values()) {
                    player.getWorld().dropItemNaturally(player.getLocation(), item);
                }
                player.sendMessage("Power-up: +" + settings.extraIceBalls() + " Ice Balls!");
            }
            case LEATHER_ARMOR -> {
                player.getInventory().setHelmet(new ItemStack(Material.LEATHER_HELMET));
                player.getInventory().setChestplate(new ItemStack(Material.LEATHER_CHESTPLATE));
                player.getInventory().setLeggings(new ItemStack(Material.LEATHER_LEGGINGS));
                player.getInventory().setBoots(new ItemStack(Material.LEATHER_BOOTS));
                player.sendMessage("Power-up: Leather Armor equipped!");
            }
            case LIGHT_FEET -> {
                lightFeetUntil.put(
                        player.getUniqueId(), System.currentTimeMillis() + settings.lightFeetSeconds() * 1000L);
                player.sendMessage("Power-up: Light Feet for " + settings.lightFeetSeconds() + " seconds!");
            }
        }
    }

    public boolean hasLightFeet(Player player) {
        Long until = lightFeetUntil.get(player.getUniqueId());
        return until != null && until > System.currentTimeMillis();
    }
}
