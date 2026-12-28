package dev.vwtfafa.crackfall.game;

import dev.vwtfafa.crackfall.GameSettings;
import dev.vwtfafa.crackfall.arena.Arena;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Frostbite;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

public final class HunterSpawner implements Listener {
    private final Plugin plugin;
    private final Game game;
    private final GameSettings settings;
    private final Random random = new Random();
    private final Set<UUID> hunters = new HashSet<>();
    private final NamespacedKey hunterKey;

    public HunterSpawner(Plugin plugin, Game game, GameSettings settings) {
        this.plugin = plugin;
        this.game = game;
        this.settings = settings;
        this.hunterKey = new NamespacedKey(plugin, "hunter");
    }

    public void spawn(Arena arena, int count) {
        World world = Bukkit.getWorld(arena.worldName());
        if (world == null) {
            return;
        }
        for (int i = 0; i < count; i++) {
            Location location = spawnLocation(arena, world);
            try {
                Entity spawned;
                if (settings.hunterType() == EntityType.FROSTBITE) {
                    spawned =
                            world.spawn(location, Frostbite.class, CreatureSpawnEvent.SpawnReason.CUSTOM, this::setup);
                } else {
                    spawned = world.spawnEntity(
                            location, settings.hunterType(), CreatureSpawnEvent.SpawnReason.CUSTOM, this::setup);
                }
                hunters.add(spawned.getUniqueId());
            } catch (IllegalArgumentException exception) {
                plugin.getLogger()
                        .warning("Could not spawn CrackFall hunter " + settings.hunterType() + ": "
                                + exception.getMessage());
            }
        }
        plugin.getLogger().info("Spawned " + hunters.size() + " CrackFall hunter(s) in " + arena.name());
    }

    private void setup(Entity entity) {
        entity.getPersistentDataContainer().set(hunterKey, PersistentDataType.STRING, "hunter");
        entity.setPersistent(true);
        if (entity instanceof LivingEntity living) {
            living.setCanPickupItems(false);
            AttributeInstance speed = living.getAttribute(Attribute.MOVEMENT_SPEED);
            if (speed != null) {
                speed.setBaseValue(speed.getBaseValue() * 1.05);
            }
        }
    }

    private Location spawnLocation(Arena arena, World world) {
        for (int attempt = 0; attempt < 30; attempt++) {
            int x = arena.minX() + random.nextInt(arena.maxX() - arena.minX() + 1);
            int z = arena.minZ() + random.nextInt(arena.maxZ() - arena.minZ() + 1);
            for (int y = arena.maxY(); y >= arena.minY(); y--) {
                Block block = world.getBlockAt(x, y, z);
                if (block.getType() == settings.floorMaterial()) {
                    return new Location(world, x + 0.5, y + 1.0, z + 0.5);
                }
            }
        }
        return arena.effectiveSpawn(world);
    }

    public void ensureTargets() {
        List<Player> alive = game.onlineAlivePlayers();
        for (UUID uuid : new ArrayList<>(hunters)) {
            Entity entity = Bukkit.getEntity(uuid);
            if (!(entity instanceof Mob mob) || !mob.isValid()) {
                hunters.remove(uuid);
                continue;
            }
            LivingEntity current = mob.getTarget();
            if (current instanceof Player player && game.isAlive(player)) {
                continue;
            }
            Player nearest = null;
            double bestDistance = Double.MAX_VALUE;
            for (Player player : alive) {
                if (player.getWorld() != mob.getWorld()) {
                    continue;
                }
                double distance = player.getLocation().distanceSquared(mob.getLocation());
                if (distance < bestDistance) {
                    bestDistance = distance;
                    nearest = player;
                }
            }
            if (nearest != null) {
                mob.setTarget(nearest);
            } else {
                mob.setTarget(null);
            }
        }
    }

    @EventHandler
    public void onTarget(EntityTargetEvent event) {
        if (!hunters.contains(event.getEntity().getUniqueId())) {
            return;
        }
        Entity target = event.getTarget();
        if (target == null) {
            return;
        }
        if (!(target instanceof Player player) || !game.isAlive(player)) {
            event.setCancelled(true);
        }
    }

    public void removeAll() {
        for (UUID uuid : new ArrayList<>(hunters)) {
            Entity entity = Bukkit.getEntity(uuid);
            if (entity != null) {
                entity.remove();
            }
        }
        hunters.clear();
    }

    public boolean isHunter(Entity entity) {
        if (entity == null) {
            return false;
        }
        if (hunters.contains(entity.getUniqueId())) {
            return true;
        }
        return entity.getPersistentDataContainer().has(hunterKey, PersistentDataType.STRING);
    }
}
