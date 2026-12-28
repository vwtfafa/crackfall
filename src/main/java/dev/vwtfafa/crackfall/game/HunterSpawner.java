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
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

public final class HunterSpawner implements Listener {
    private final Plugin plugin;
    private final Game game;
    private final GameSettings settings;
    private final Random random = new Random();
    private final Set<UUID> hunters = new HashSet<>();
    private final List<PendingRespawn> pendingRespawns = new ArrayList<>();
    private final NamespacedKey hunterKey;

    private record PendingRespawn(long dueTick, boolean baby) {}

    public HunterSpawner(Plugin plugin, Game game, GameSettings settings) {
        this.plugin = plugin;
        this.game = game;
        this.settings = settings;
        this.hunterKey = new NamespacedKey(plugin, "hunter");
    }

    public void spawn(Arena arena, int count, boolean baby) {
        World world = Bukkit.getWorld(arena.worldName());
        if (world == null) {
            return;
        }
        int spawnedCount = 0;
        for (int i = 0; i < count; i++) {
            Location location = spawnLocation(arena, world);
            try {
                Entity spawned;
                if (settings.hunterType() == EntityType.FROSTBITE) {
                    spawned = world.spawn(location, Frostbite.class, CreatureSpawnEvent.SpawnReason.CUSTOM, entity -> {
                        setup(entity);
                        if (baby && entity instanceof Frostbite frostbite) {
                            frostbite.setBaby(true);
                        }
                    });
                } else {
                    spawned = world.spawnEntity(
                            location, settings.hunterType(), CreatureSpawnEvent.SpawnReason.CUSTOM, entity -> {
                                setup(entity);
                                if (baby && entity instanceof org.bukkit.entity.Zombie zombie) {
                                    zombie.setBaby(true);
                                }
                            });
                }
                hunters.add(spawned.getUniqueId());
                spawnedCount++;
            } catch (IllegalArgumentException exception) {
                plugin.getLogger()
                        .warning("Could not spawn CrackFall hunter " + settings.hunterType() + ": "
                                + exception.getMessage());
            }
        }
        plugin.getLogger()
                .info("Spawned " + spawnedCount + (baby ? " baby" : "") + " CrackFall hunter(s) in " + arena.name());
    }

    private void setup(Entity entity) {
        entity.getPersistentDataContainer().set(hunterKey, PersistentDataType.STRING, "hunter");
        entity.setPersistent(true);
        if (entity instanceof LivingEntity living) {
            living.setCanPickupItems(false);
            AttributeInstance speed = living.getAttribute(Attribute.MOVEMENT_SPEED);
            if (speed != null) {
                speed.setBaseValue(speed.getBaseValue() * settings.hunterSpeedMultiplier());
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

    public void tick(long elapsedTicks, Arena arena) {
        reclaimFallenHunters(elapsedTicks);
        if (!pendingRespawns.isEmpty()) {
            List<PendingRespawn> due = new ArrayList<>();
            for (PendingRespawn pending : pendingRespawns) {
                if (pending.dueTick() <= elapsedTicks) {
                    due.add(pending);
                }
            }
            pendingRespawns.removeAll(due);
            for (PendingRespawn pending : due) {
                spawn(arena, 1, pending.baby());
            }
        }
        ensureTargets();
    }

    private void reclaimFallenHunters(long elapsedTicks) {
        int killHeight = game.getCurrentKillHeight();
        for (UUID uuid : new ArrayList<>(hunters)) {
            Entity entity = Bukkit.getEntity(uuid);
            if (entity == null || !entity.isValid()) {
                hunters.remove(uuid);
                continue;
            }
            if (entity.getLocation().getY() >= killHeight) {
                continue;
            }
            boolean baby = entity instanceof org.bukkit.entity.Zombie zombie && zombie.isBaby();
            hunters.remove(uuid);
            game.notifyHunterFell(entity);
            entity.remove();
            if (settings.hunterRespawnDelaySeconds() > 0) {
                pendingRespawns.add(
                        new PendingRespawn(elapsedTicks + settings.hunterRespawnDelaySeconds() * 20L, baby));
            }
        }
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

    public int activeCount() {
        return hunters.size();
    }

    public void removeAll() {
        for (UUID uuid : new ArrayList<>(hunters)) {
            Entity entity = Bukkit.getEntity(uuid);
            if (entity != null) {
                entity.remove();
            }
        }
        hunters.clear();
        pendingRespawns.clear();
        removeOrphans();
    }

    /**
     * Removes hunters left behind by a crash or server restart. Active hunters are
     * tracked in {@link #hunters}; every other entity carrying the hunter tag is an orphan.
     */
    public void removeOrphans() {
        int removed = 0;
        for (World world : Bukkit.getWorlds()) {
            for (Entity entity : world.getEntities()) {
                if (isOrphan(entity)) {
                    entity.remove();
                    removed++;
                }
            }
        }
        if (removed > 0) {
            plugin.getLogger().info("Removed " + removed + " orphaned CrackFall hunter(s)");
        }
    }

    private boolean isOrphan(Entity entity) {
        return entity.getPersistentDataContainer().has(hunterKey, PersistentDataType.STRING)
                && !hunters.contains(entity.getUniqueId());
    }

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        for (Entity entity : event.getEntities()) {
            if (isOrphan(entity)) {
                entity.remove();
            }
        }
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
