package dev.vwtfafa.crackfall.game;

import dev.vwtfafa.crackfall.GameSettings;
import dev.vwtfafa.crackfall.Messages;
import dev.vwtfafa.crackfall.arena.Arena;
import dev.vwtfafa.crackfall.arena.ArenaManager;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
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
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionType;

public final class PowerUpManager implements Listener {
    public enum Type {
        EXTRA_ICE_BALLS,
        STANDHAFT,
        LIGHT_FEET,
        FREEZING_POTION
    }

    private static final double STANDHAFT_RESISTANCE = 0.75;

    private final Plugin plugin;
    private final Game game;
    private final ArenaManager arenas;
    private final GameSettings settings;
    private final Messages messages;
    private final Random random = new Random();
    private final NamespacedKey powerUpKey;
    private final NamespacedKey standhaftKey;
    private final Set<UUID> activeItems = new HashSet<>();
    private final Map<UUID, Long> lightFeetUntilTick = new HashMap<>();
    private final Map<UUID, Long> standhaftUntilTick = new HashMap<>();
    private long currentTick;
    private long nextSpawnTick;

    public PowerUpManager(Plugin plugin, Game game, ArenaManager arenas, GameSettings settings, Messages messages) {
        this.plugin = plugin;
        this.game = game;
        this.arenas = arenas;
        this.settings = settings;
        this.messages = messages;
        this.powerUpKey = new NamespacedKey(plugin, "powerup");
        this.standhaftKey = new NamespacedKey(plugin, "standhaft");
    }

    public void start() {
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
        lightFeetUntilTick.clear();
        for (UUID uuid : new ArrayList<>(standhaftUntilTick.keySet())) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) {
                removeStandhaft(player);
            }
        }
        standhaftUntilTick.clear();
        currentTick = 0L;
    }

    public void clearEffects(Player player) {
        lightFeetUntilTick.remove(player.getUniqueId());
        if (standhaftUntilTick.remove(player.getUniqueId()) != null) {
            removeStandhaft(player);
        }
    }

    private void removeStandhaft(Player player) {
        org.bukkit.attribute.AttributeInstance resistance =
                player.getAttribute(org.bukkit.attribute.Attribute.KNOCKBACK_RESISTANCE);
        if (resistance != null) {
            resistance.removeModifier(standhaftKey);
        }
    }

    public void tick(long elapsedTicks, Arena arena, Set<UUID> alivePlayers) {
        currentTick = elapsedTicks;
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
        lightFeetUntilTick.entrySet().removeIf(entry -> entry.getValue() <= currentTick);
        for (Map.Entry<UUID, Long> entry : new ArrayList<>(standhaftUntilTick.entrySet())) {
            if (entry.getValue() > currentTick) {
                continue;
            }
            standhaftUntilTick.remove(entry.getKey());
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player != null) {
                removeStandhaft(player);
            }
        }
        for (UUID uuid : new HashSet<>(lightFeetUntilTick.keySet())) {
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
            block.getWorld()
                    .spawnParticle(
                            Particle.SNOWFLAKE,
                            block.getX() + 0.5,
                            block.getY() + 1.0,
                            block.getZ() + 0.5,
                            2,
                            0.2,
                            0.05,
                            0.2,
                            0.0);
        }
    }

    public long lightFeetRemainingTicks(Player player) {
        Long until = lightFeetUntilTick.get(player.getUniqueId());
        return until == null ? 0L : Math.max(0L, until - currentTick);
    }

    public long standhaftRemainingTicks(Player player) {
        Long until = standhaftUntilTick.get(player.getUniqueId());
        return until == null ? 0L : Math.max(0L, until - currentTick);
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
            case STANDHAFT -> new ItemStack(Material.SHIELD);
            case LIGHT_FEET -> new ItemStack(Material.FEATHER);
            case FREEZING_POTION -> createFreezingPotion();
        };
        ItemMeta meta = stack.getItemMeta();
        meta.getPersistentDataContainer().set(powerUpKey, PersistentDataType.STRING, type.name());
        meta.displayName(powerUpName(type).decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
        stack.setItemMeta(meta);
        return stack;
    }

    private ItemStack createFreezingPotion() {
        ItemStack stack = new ItemStack(Material.SPLASH_POTION);
        if (stack.getItemMeta() instanceof PotionMeta meta) {
            meta.setBasePotionType(PotionType.FREEZING);
            meta.setColor(org.bukkit.Color.fromRGB(0x9FE8FF));
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private Component powerUpName(Type type) {
        return switch (type) {
            case EXTRA_ICE_BALLS -> messages.get("powerup.item.extra-ice-balls");
            case STANDHAFT -> messages.get("powerup.item.standhaft");
            case LIGHT_FEET -> messages.get("powerup.item.light-feet");
            case FREEZING_POTION -> messages.get("powerup.item.freezing-potion");
        };
    }

    @EventHandler
    public void onPickup(EntityPickupItemEvent event) {
        ItemStack stack = event.getItem().getItemStack();
        ItemMeta meta = stack.getItemMeta();
        String value = meta.getPersistentDataContainer().get(powerUpKey, PersistentDataType.STRING);
        if (value == null) {
            return;
        }
        if (!(event.getEntity() instanceof Player player) || !game.isAlive(player)) {
            event.setCancelled(true);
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
                messages.send(
                        player,
                        "powerup.extra-ice-balls",
                        "amount",
                        String.valueOf(settings.extraIceBalls()),
                        "item",
                        settings.projectileMaterial().name().toLowerCase().replace('_', ' '));
            }
            case STANDHAFT -> {
                org.bukkit.attribute.AttributeInstance resistance =
                        player.getAttribute(org.bukkit.attribute.Attribute.KNOCKBACK_RESISTANCE);
                if (resistance != null) {
                    resistance.removeModifier(standhaftKey);
                    resistance.addTransientModifier(new org.bukkit.attribute.AttributeModifier(
                            standhaftKey,
                            STANDHAFT_RESISTANCE,
                            org.bukkit.attribute.AttributeModifier.Operation.ADD_NUMBER));
                }
                standhaftUntilTick.put(player.getUniqueId(), currentTick + settings.knockbackResistanceSeconds() * 20L);
                messages.send(
                        player, "powerup.standhaft", "seconds", String.valueOf(settings.knockbackResistanceSeconds()));
            }
            case LIGHT_FEET -> {
                lightFeetUntilTick.put(player.getUniqueId(), currentTick + settings.lightFeetSeconds() * 20L);
                messages.send(player, "powerup.light-feet", "seconds", String.valueOf(settings.lightFeetSeconds()));
            }
            case FREEZING_POTION -> {
                ItemStack potion = createFreezingPotion();
                Map<Integer, ItemStack> leftover = player.getInventory().addItem(potion);
                for (ItemStack item : leftover.values()) {
                    player.getWorld().dropItemNaturally(player.getLocation(), item);
                }
                messages.send(
                        player, "powerup.freezing-potion", "item", messages.plain("powerup.item.freezing-potion"));
            }
        }
    }

    public boolean hasLightFeet(Player player) {
        Long until = lightFeetUntilTick.get(player.getUniqueId());
        return until != null && until > currentTick;
    }
}
