package dev.vwtfafa.crackfall.game;

import dev.vwtfafa.crackfall.GameSettings;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.entity.IceBall;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Snowball;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;

public final class CombatListener implements Listener {
    private final Game game;
    private final GameSettings settings;
    private final NamespacedKey projectileKey;

    public CombatListener(Plugin plugin, Game game, GameSettings settings) {
        this.game = game;
        this.settings = settings;
        this.projectileKey = new NamespacedKey(plugin, "ice_ball");
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        if (event.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_AIR
                && event.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Player player = event.getPlayer();
        if (game.getState() != Game.State.RUNNING || !game.isAlive(player)) {
            return;
        }
        ItemStack item = event.getItem();
        if (item == null || item.getType() != settings.projectileMaterial()) {
            return;
        }
        event.setCancelled(true);
        if (item.getAmount() <= 0) {
            return;
        }

        Vector direction = player.getEyeLocation().getDirection().normalize().multiply(settings.iceBallSpeed());
        Class<? extends Projectile> projectileClass =
                settings.projectileMaterial() == Material.ICE_BALL ? IceBall.class : Snowball.class;
        Projectile projectile = player.launchProjectile(projectileClass, direction);
        projectile.setVelocity(direction);
        projectile.getPersistentDataContainer().set(projectileKey, PersistentDataType.STRING, "1");
        game.recordThrow(player);
        if (player.getGameMode() != GameMode.CREATIVE) {
            item.setAmount(item.getAmount() - 1);
            player.updateInventory();
        }
    }

    @EventHandler
    public void onProjectileHit(ProjectileHitEvent event) {
        Projectile projectile = event.getEntity();
        if (!projectile.getPersistentDataContainer().has(projectileKey, PersistentDataType.STRING)) {
            return;
        }
        Entity hit = event.getHitEntity();
        if (hit instanceof LivingEntity living) {
            boolean targetable = (living instanceof Player target && game.isAlive(target))
                    || game.hunterSpawner().isHunter(living);
            if (targetable) {
                if (projectile.getShooter() instanceof Player shooter) {
                    if (living instanceof Player target) {
                        game.recordPlayerHit(shooter, target);
                    } else {
                        game.recordHunterHit(shooter, living);
                    }
                }
                Vector push = projectile.getVelocity().clone();
                push.setY(0);
                if (push.lengthSquared() > 0.0001) {
                    push.normalize().multiply(settings.iceBallKnockback());
                } else {
                    push.zero();
                }
                push.setY(Math.max(0.25, projectile.getVelocity().getY() * 0.2));
                living.setVelocity(living.getVelocity().add(push));
            }
        }
        event.setCancelled(true);
        projectile.remove();
    }

    @EventHandler
    public void onDamage(EntityDamageEvent event) {
        Entity entity = event.getEntity();
        if (entity instanceof Player player && game.isParticipant(player)) {
            if (event.getCause() == EntityDamageEvent.DamageCause.KILL) {
                return;
            }
            event.setCancelled(true);
            return;
        }
        if (event.getCause() == EntityDamageEvent.DamageCause.FREEZE && entity instanceof Player player) {
            if (game.getArena() != null
                    && player.getWorld().getName().equals(game.getArena().worldName())) {
                event.setCancelled(true);
                return;
            }
        }
        if (event instanceof EntityDamageByEntityEvent byEntity) {
            Entity damager = byEntity.getDamager();
            if (game.hunterSpawner().isHunter(damager) || game.hunterSpawner().isHunter(entity)) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler
    public void onBlockBreak(BlockBreakEvent event) {
        if (game.isParticipant(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onBlockPlace(BlockPlaceEvent event) {
        if (game.isParticipant(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent event) {
        if (game.isParticipant(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onFood(FoodLevelChangeEvent event) {
        if (event.getEntity() instanceof Player player && game.isParticipant(player)) {
            event.setCancelled(true);
        }
    }
}
