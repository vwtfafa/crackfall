package dev.vwtfafa.crackfall.arena;

import java.util.ArrayDeque;
import java.util.Map;
import java.util.Queue;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.BoundingBox;

public final class ArenaResetter {
    private final Plugin plugin;
    private final int blocksPerTick;

    public ArenaResetter(Plugin plugin) {
        this.plugin = plugin;
        this.blocksPerTick = plugin.getConfig().getInt("blocks-per-tick", 500);
    }

    public void reset(Arena arena, Map<String, String> snapshot, Runnable onComplete) {
        clearEntities(arena);
        Queue<Map.Entry<String, String>> blocks = new ArrayDeque<>(snapshot.entrySet());

        BukkitTask[] taskHolder = new BukkitTask[1];
        taskHolder[0] = Bukkit.getScheduler()
                .runTaskTimer(
                        plugin,
                        () -> {
                            int remaining = Math.max(1, blocksPerTick);
                            while (remaining-- > 0 && !blocks.isEmpty()) {
                                Map.Entry<String, String> entry = blocks.remove();
                                String[] parts = entry.getKey().split(":", 4);
                                if (parts.length != 4) {
                                    continue;
                                }

                                int x = Integer.parseInt(parts[1]);
                                int y = Integer.parseInt(parts[2]);
                                int z = Integer.parseInt(parts[3]);
                                World world = Bukkit.getWorld(parts[0]);
                                if (world == null) {
                                    continue;
                                }

                                try {
                                    BlockData blockData = Bukkit.createBlockData(entry.getValue());
                                    world.getBlockAt(x, y, z).setBlockData(blockData, false);
                                } catch (IllegalArgumentException exception) {
                                    plugin.getLogger()
                                            .warning("Could not restore block data for " + arena.name() + ": "
                                                    + entry.getValue());
                                }
                            }

                            if (blocks.isEmpty()) {
                                Bukkit.getScheduler().cancelTask(taskHolder[0].getTaskId());
                                onComplete.run();
                            }
                        },
                        0L,
                        1L);
    }

    private void clearEntities(Arena arena) {
        World world = Bukkit.getWorld(arena.worldName());
        if (world == null) {
            return;
        }
        BoundingBox box = new BoundingBox(
                arena.minX() - 1,
                arena.minY() - 2,
                arena.minZ() - 1,
                arena.maxX() + 2,
                arena.maxY() + 4,
                arena.maxZ() + 2);
        for (Entity entity : world.getNearbyEntities(box)) {
            if (entity instanceof Player) {
                continue;
            }
            if (entity instanceof Item
                    || entity instanceof Projectile
                    || entity instanceof LivingEntity
                    || entity instanceof ExperienceOrb
                    || entity instanceof FallingBlock
                    || entity instanceof TNTPrimed) {
                entity.remove();
            }
        }
    }
}
