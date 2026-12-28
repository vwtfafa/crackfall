package dev.vwtfafa.crackfall.game;

import dev.vwtfafa.crackfall.GameSettings;
import dev.vwtfafa.crackfall.arena.Arena;
import java.util.HashMap;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Frostbite;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.plugin.Plugin;

public final class FloorBreaker implements Listener {
    private final Plugin plugin;
    private final Game game;
    private final GameSettings settings;
    private final Map<String, Integer> scheduled = new HashMap<>();

    public FloorBreaker(Plugin plugin, Game game, GameSettings settings) {
        this.plugin = plugin;
        this.game = game;
        this.settings = settings;
    }

    @EventHandler
    public void onMove(PlayerMoveEvent event) {
        if (!settings.simulatedBreaking()) {
            return;
        }
        if (game.getState() != Game.State.RUNNING || !game.isAlive(event.getPlayer())) {
            return;
        }
        Location from = event.getFrom();
        Location to = event.getTo();
        if (from.getBlockX() == to.getBlockX()
                && from.getBlockY() == to.getBlockY()
                && from.getBlockZ() == to.getBlockZ()) {
            return;
        }
        Arena arena = game.getArena();
        if (arena == null || !arena.containsBlock(to.getBlockX(), to.getBlockY() - 1, to.getBlockZ())) {
            return;
        }
        Block below = to.getBlock().getRelative(BlockFace.DOWN);
        if (below.getType() != settings.floorMaterial()) {
            return;
        }
        String key = below.getWorld().getName() + ":" + below.getX() + ":" + below.getY() + ":" + below.getZ();
        if (scheduled.containsKey(key)) {
            return;
        }
        scheduled.put(key, 1);
        Bukkit.getScheduler()
                .runTaskLater(
                        plugin,
                        () -> {
                            scheduled.remove(key);
                            if (game.getState() != Game.State.RUNNING) {
                                return;
                            }
                            Arena current = game.getArena();
                            if (current == null || !current.containsBlock(below.getX(), below.getY(), below.getZ())) {
                                return;
                            }
                            if (below.getType() == settings.floorMaterial()) {
                                below.setType(org.bukkit.Material.AIR, false);
                            }
                        },
                        settings.simulatedBreakDelayTicks());
    }

    @EventHandler
    public void onEntityChangeBlock(EntityChangeBlockEvent event) {
        if (event.getBlock().getType() != settings.floorMaterial()) {
            return;
        }
        Entity entity = event.getEntity();
        if (entity instanceof Frostbite || game.hunterSpawner().isHunter(entity)) {
            event.setCancelled(true);
            return;
        }
        if (entity instanceof org.bukkit.entity.Projectile projectile) {
            Entity shooter = projectile.getShooter() instanceof Entity shooterEntity ? shooterEntity : null;
            if (shooter instanceof Frostbite
                    || (shooter != null && game.hunterSpawner().isHunter(shooter))) {
                event.setCancelled(true);
            }
        }
    }
}
