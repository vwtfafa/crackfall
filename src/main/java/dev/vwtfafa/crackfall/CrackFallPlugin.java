package dev.vwtfafa.crackfall;

import dev.vwtfafa.crackfall.arena.ArenaManager;
import dev.vwtfafa.crackfall.arena.ArenaResetter;
import dev.vwtfafa.crackfall.command.CrackFallCommand;
import dev.vwtfafa.crackfall.game.CombatListener;
import dev.vwtfafa.crackfall.game.FloorBreaker;
import dev.vwtfafa.crackfall.game.Game;
import dev.vwtfafa.crackfall.game.GameListener;
import dev.vwtfafa.crackfall.stats.StatsManager;
import java.util.Objects;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

public final class CrackFallPlugin extends JavaPlugin {
    private ArenaManager arenaManager;
    private ArenaResetter arenaResetter;
    private Game game;
    private Messages messages;
    private StatsManager statsManager;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        messages = new Messages(this);
        GameSettings settings = GameSettings.load(this);
        arenaResetter = new ArenaResetter(this);
        arenaManager = new ArenaManager(this, arenaResetter, messages);
        arenaManager.load();
        statsManager = new StatsManager(this);
        game = new Game(this, arenaManager, settings, messages, statsManager);
        game.hunterSpawner().removeOrphans();

        getServer().getPluginManager().registerEvents(new GameListener(game), this);
        getServer().getPluginManager().registerEvents(new CombatListener(this, game, settings), this);
        getServer().getPluginManager().registerEvents(new FloorBreaker(this, game, settings), this);
        getServer().getPluginManager().registerEvents(game.hunterSpawner(), this);
        getServer().getPluginManager().registerEvents(game.powerUpManager(), this);

        PluginCommand command =
                Objects.requireNonNull(getCommand("crackfall"), "plugin.yml command crackfall is missing");
        CrackFallCommand executor = new CrackFallCommand(arenaManager, game, messages);
        command.setExecutor(executor);
        command.setTabCompleter(executor);

        getLogger()
                .info("CrackFall enabled (floor=" + settings.floorMaterial() + ", projectile="
                        + settings.projectileMaterial() + ", hunter=" + settings.hunterType() + ")");
    }

    @Override
    public void onDisable() {
        if (game != null) {
            game.shutdown();
        }
        if (arenaManager != null) {
            arenaManager.save();
        }
        if (statsManager != null) {
            statsManager.saveIfDirty();
        }
        getLogger().info("CrackFall disabled");
    }
}
