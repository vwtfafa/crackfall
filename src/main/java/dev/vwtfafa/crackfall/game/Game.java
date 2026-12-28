package dev.vwtfafa.crackfall.game;

import dev.vwtfafa.crackfall.GameSettings;
import dev.vwtfafa.crackfall.Messages;
import dev.vwtfafa.crackfall.arena.Arena;
import dev.vwtfafa.crackfall.arena.ArenaBorder;
import dev.vwtfafa.crackfall.arena.ArenaManager;
import dev.vwtfafa.crackfall.stats.StatsManager;
import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.GameMode;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.jspecify.annotations.Nullable;

public final class Game {
    public enum State {
        WAITING,
        COUNTDOWN,
        RUNNING,
        RESETTING
    }

    private record HitRecord(UUID attacker, long tick) {}

    private final Plugin plugin;
    private final ArenaManager arenaManager;
    private final GameSettings settings;
    private final Messages messages;
    private final StatsManager stats;
    private final HunterSpawner hunterSpawner;
    private final PowerUpManager powerUpManager;
    private final ArenaBorder arenaBorder;
    private final Set<UUID> participants = new LinkedHashSet<>();
    private final Set<UUID> alive = new LinkedHashSet<>();
    private final Set<UUID> externalSpectators = new LinkedHashSet<>();
    private final Map<UUID, PlayerSession> sessions = new HashMap<>();
    private final Map<UUID, String> sessionNames = new HashMap<>();
    private final Map<UUID, Integer> placements = new HashMap<>();
    private final Map<UUID, String> eliminationReasons = new HashMap<>();
    private final Map<UUID, Long> survivalTicks = new HashMap<>();
    private final Map<UUID, HitRecord> lastHits = new HashMap<>();
    private final Map<UUID, HitRecord> lastHunterHits = new HashMap<>();
    private final Set<UUID> hitVictims = new LinkedHashSet<>();
    private final Set<UUID> threwThisRound = new LinkedHashSet<>();
    private final Set<UUID> leftTopLayer = new LinkedHashSet<>();
    private final Set<UUID> stoodOnBottomLayer = new LinkedHashSet<>();
    private final NamespacedKey compassKey;
    private final BossBar bossBar =
            BossBar.bossBar(Component.empty(), 1.0f, BossBar.Color.BLUE, BossBar.Overlay.PROGRESS);
    private State state = State.WAITING;
    private @Nullable Arena arena;
    private @Nullable BukkitTask countdownTask;
    private @Nullable BukkitTask gameTask;
    private int countdownSecondsLeft;
    private boolean forcedStart;
    private long elapsedTicks;
    private int currentKillHeight;
    private int nextKillRiseTick;
    private boolean huntersSpawned;
    private boolean babyHuntersSpawned;
    private boolean hunterWarningSent;
    private boolean killHeightWarningSent;
    private boolean stopRequested;
    private @Nullable String forcedWinner;
    private final Random random = new Random();

    public Game(
            Plugin plugin, ArenaManager arenaManager, GameSettings settings, Messages messages, StatsManager stats) {
        this.plugin = plugin;
        this.arenaManager = arenaManager;
        this.settings = settings;
        this.messages = messages;
        this.stats = stats;
        this.hunterSpawner = new HunterSpawner(plugin, this, settings);
        this.powerUpManager = new PowerUpManager(plugin, this, arenaManager, settings, messages);
        this.arenaBorder = new ArenaBorder(plugin);
        this.compassKey = new NamespacedKey(plugin, "spectate_compass");
        this.arenaBorder.restoreLeftovers();
        loadSessions();
    }

    public StatsManager stats() {
        return stats;
    }

    public HunterSpawner hunterSpawner() {
        return hunterSpawner;
    }

    public PowerUpManager powerUpManager() {
        return powerUpManager;
    }

    public State getState() {
        return state;
    }

    public @Nullable Arena getArena() {
        return arena;
    }

    public boolean isParticipant(Player player) {
        return participants.contains(player.getUniqueId());
    }

    public boolean isAlive(Player player) {
        return alive.contains(player.getUniqueId());
    }

    public int getCurrentKillHeight() {
        return currentKillHeight;
    }

    public long getElapsedTicks() {
        return elapsedTicks;
    }

    public void sendStatus(CommandSender sender) {
        String arenaName = arena == null ? "-" : arena.name();
        int killHeight = state == State.RUNNING ? currentKillHeight : 0;
        messages.send(
                sender,
                "command.status",
                "state",
                state.name().toLowerCase(Locale.ROOT),
                "arena",
                arenaName,
                "players",
                String.valueOf(participants.size()),
                "alive",
                String.valueOf(alive.size()),
                "kill_height",
                String.valueOf(killHeight),
                "time",
                formatDuration(elapsedTicks / 20L));
    }

    public void listParticipants(CommandSender sender) {
        if (participants.isEmpty()) {
            messages.send(sender, "command.list-empty");
            return;
        }
        messages.send(sender, "command.list-header", "count", String.valueOf(participants.size()));
        for (UUID uuid : participants) {
            Player online = Bukkit.getPlayer(uuid);
            String name = online != null ? online.getName() : sessionNames.getOrDefault(uuid, uuid.toString());
            String key;
            if (state == State.RUNNING) {
                key = alive.contains(uuid) ? "command.list-entry-alive" : "command.list-entry-eliminated";
            } else {
                key = "command.list-entry-waiting";
            }
            messages.send(sender, key, "player", name);
        }
    }

    public static String formatDuration(long totalSeconds) {
        long seconds = Math.max(0L, totalSeconds);
        return String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
    }

    public void stopGame(CommandSender sender) {
        if (state == State.RESETTING) {
            messages.send(sender, "game.reset-in-progress");
            return;
        }
        if (state == State.RUNNING) {
            stopRequested = true;
            finishRound();
            messages.send(sender, "command.stop-done");
            return;
        }
        if (participants.isEmpty()) {
            messages.send(sender, "game.nothing-to-stop");
            return;
        }
        cancelCountdown();
        state = State.WAITING;
        hideBossBarFromAll();
        broadcast("game.round-stopped");
        restoreParticipants(false);
        arena = null;
        debug("stopGame: game stopped by " + sender.getName());
        messages.send(sender, "command.stop-done");
    }

    public List<Player> onlineAlivePlayers() {
        List<Player> players = new ArrayList<>();
        for (UUID uuid : alive) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null && player.isOnline()) {
                players.add(player);
            }
        }
        return players;
    }

    public void join(Player player, @Nullable String arenaName) {
        if (state == State.RESETTING) {
            messages.send(player, "game.reset-in-progress");
            return;
        }
        if (state == State.RUNNING) {
            messages.send(player, "game.round-running");
            return;
        }
        if (participants.contains(player.getUniqueId())) {
            messages.send(player, "game.already-joined");
            return;
        }

        if (arenaName != null) {
            if (arena != null && !arena.name().equalsIgnoreCase(arenaName)) {
                if (state != State.WAITING) {
                    messages.send(player, "game.other-arena-active", "arena", arena.name());
                    return;
                }
                // No round is running and no countdown can be active in WAITING,
                // so the waiting players may switch to a newly requested arena.
                arena = null;
            }
            if (arena == null) {
                Arena selected = arenaManager.getArena(arenaName);
                if (selected == null) {
                    messages.send(player, "game.unknown-arena", "arena", arenaName);
                    return;
                }
                if (Bukkit.getWorld(selected.worldName()) == null) {
                    messages.send(player, "game.arena-world-unloaded", "arena", selected.name());
                    return;
                }
                arena = selected;
            }
        } else if (arena == null) {
            Arena selected = null;
            if (arenaManager.arenaNames().size() == 1) {
                selected = arenaManager.getArena(
                        arenaManager.arenaNames().iterator().next());
            }
            if (selected == null) {
                if (arenaManager.arenaNames().isEmpty()) {
                    messages.send(player, "game.no-arenas");
                } else {
                    messages.send(player, "game.choose-arena");
                }
                return;
            }
            if (Bukkit.getWorld(selected.worldName()) == null) {
                messages.send(player, "game.arena-world-unloaded", "arena", selected.name());
                return;
            }
            arena = selected;
        }

        applyArenaWorldRules(arena);
        sessions.put(player.getUniqueId(), PlayerSession.capture(player));
        sessionNames.put(player.getUniqueId(), player.getName());
        saveSessions();
        participants.add(player.getUniqueId());
        debug("join: player=" + player.getName() + " arena=" + arena.name() + " state=" + state + " participants="
                + participants.size());
        Location waitingSpot = arenaManager.getLobby();
        if (waitingSpot == null || waitingSpot.getWorld() == null) {
            World world = Bukkit.getWorld(arena.worldName());
            waitingSpot = world == null ? null : arena.effectiveSpawn(world);
        }
        if (waitingSpot != null) {
            resetPlayerForGame(player, waitingSpot);
        }
        broadcast(
                "game.joined",
                "player",
                player.getName(),
                "arena",
                arena.name(),
                "count",
                String.valueOf(participants.size()),
                "required",
                String.valueOf(settings.requiredPlayers()));
        refreshTabNames();

        if (state == State.WAITING && participants.size() >= settings.requiredPlayers()) {
            startCountdown(false);
        }
    }

    private void applyArenaWorldRules(Arena targetArena) {
        World world = Bukkit.getWorld(targetArena.worldName());
        if (world == null) {
            return;
        }
        if (!Boolean.FALSE.equals(world.getGameRuleValue(GameRule.DO_MOB_SPAWNING))) {
            world.setGameRule(GameRule.DO_MOB_SPAWNING, false);
        }
        if (!Boolean.FALSE.equals(world.getGameRuleValue(GameRule.MOB_GRIEFING))) {
            world.setGameRule(GameRule.MOB_GRIEFING, false);
        }
    }

    public void requestStart(Player sender) {
        if (state == State.RUNNING || state == State.RESETTING) {
            messages.send(sender, "game.round-running");
            return;
        }
        if (state == State.COUNTDOWN) {
            messages.send(sender, "game.countdown-running");
            return;
        }
        if (arena == null || participants.isEmpty()) {
            messages.send(sender, "game.no-players-joined");
            return;
        }
        startCountdown(true);
    }

    private void startCountdown(boolean force) {
        state = State.COUNTDOWN;
        forcedStart = force;
        countdownSecondsLeft = settings.countdownSeconds();
        debug("countdown started: force=" + force + " seconds=" + countdownSecondsLeft + " participants="
                + participants.size());
        broadcast("game.countdown-started", "seconds", String.valueOf(countdownSecondsLeft));
        updateBossBar();
        if (countdownSecondsLeft <= 0) {
            beginRound();
            return;
        }
        countdownTask = Bukkit.getScheduler().runTaskTimer(plugin, this::countdownTick, 20L, 20L);
    }

    private void countdownTick() {
        if (state != State.COUNTDOWN) {
            cancelCountdown();
            return;
        }
        if (!forcedStart && participants.size() < settings.requiredPlayers()) {
            cancelCountdown();
            state = State.WAITING;
            broadcast("game.countdown-cancelled");
            if (participants.isEmpty()) {
                arena = null;
            }
            return;
        }
        countdownSecondsLeft--;
        debug("countdown tick: " + countdownSecondsLeft + "s left, participants=" + participants.size());
        if (countdownSecondsLeft <= 0) {
            cancelCountdown();
            beginRound();
            return;
        }
        if (countdownSecondsLeft <= 10 || countdownSecondsLeft % 10 == 0) {
            broadcast("game.countdown-tick", "seconds", String.valueOf(countdownSecondsLeft));
        }
        if (countdownSecondsLeft <= 3 && countdownSecondsLeft > 0) {
            Component title = messages.get("title.countdown", "seconds", String.valueOf(countdownSecondsLeft));
            float pitch = 1.0f + (3 - countdownSecondsLeft) * 0.15f;
            for (UUID uuid : participants) {
                Player player = Bukkit.getPlayer(uuid);
                if (player != null && player.isOnline()) {
                    sendTitle(player, title, Component.empty(), 0, 25, 5);
                    playSound(player, Sound.BLOCK_NOTE_BLOCK_HAT, pitch);
                }
            }
        }
        updateBossBar();
    }

    private void cancelCountdown() {
        if (countdownTask != null) {
            countdownTask.cancel();
            countdownTask = null;
        }
    }

    private void beginRound() {
        if (arena == null) {
            return;
        }
        World world = Bukkit.getWorld(arena.worldName());
        if (world == null) {
            broadcast("game.arena-world-unloaded", "arena", arena.name());
            state = State.WAITING;
            return;
        }
        applyArenaWorldRules(arena);
        arenaBorder.place(arena, settings);
        state = State.RUNNING;
        alive.clear();
        alive.addAll(participants);
        placements.clear();
        eliminationReasons.clear();
        survivalTicks.clear();
        lastHits.clear();
        lastHunterHits.clear();
        hitVictims.clear();
        threwThisRound.clear();
        leftTopLayer.clear();
        stoodOnBottomLayer.clear();
        elapsedTicks = 0;
        currentKillHeight = arena.minY() - settings.killHeightOffset();
        debug("beginRound: arena=" + arena.name() + " alive=" + alive.size() + " killHeight=" + currentKillHeight
                + " arenaBounds=" + arena.minY() + ".." + arena.maxY());
        nextKillRiseTick =
                settings.killHeightRiseSeconds() > 0 ? settings.killHeightRiseSeconds() * 20 : Integer.MAX_VALUE;
        huntersSpawned = false;
        babyHuntersSpawned = false;
        hunterWarningSent = false;
        killHeightWarningSent = false;
        stopRequested = false;
        forcedWinner = null;
        hunterSpawner.removeAll();
        powerUpManager.start();

        int index = 0;
        for (UUID uuid : participants) {
            Player player = Bukkit.getPlayer(uuid);
            if (player == null || !player.isOnline()) {
                continue;
            }
            Location spawn = spawnSpot(arena, world, index++);
            debug("teleport to arena spawn: player=" + player.getName() + " loc=" + spawn.getX() + "," + spawn.getY()
                    + "," + spawn.getZ());
            resetPlayerForGame(player, spawn);
            player.getInventory()
                    .setItem(0, new ItemStack(settings.projectileMaterial(), settings.iceBallsPerPlayer()));
            String itemName = settings.projectileMaterial().name().toLowerCase().replace('_', ' ') + "s";
            messages.send(
                    player, "game.loadout", "amount", String.valueOf(settings.iceBallsPerPlayer()), "item", itemName);
            int hunterWave = settings.huntersFor(participants.size());
            if (hunterWave > 0) {
                messages.send(
                        player,
                        "game.hunters-arrive-soon",
                        "hunters",
                        String.valueOf(hunterWave),
                        "seconds",
                        String.valueOf(settings.hunterDelaySeconds()));
                if (settings.hunterBabyDelaySeconds() > 0 && settings.babyHuntersFor(participants.size()) > 0) {
                    messages.send(
                            player,
                            "game.baby-hunters-arrive-soon",
                            "seconds",
                            String.valueOf(settings.hunterDelaySeconds() + settings.hunterBabyDelaySeconds()));
                }
            }
        }
        broadcast("game.floor-cracks");
        if (participants.size() == 1 && settings.allowSolo()) {
            broadcast("game.solo-practice");
        }
        sendTitleToAll(messages.get("title.go"), messages.get("title.go-subtitle"), 0, 20, 10);
        playSoundToAll(Sound.ENTITY_PLAYER_LEVELUP, 1.2f);
        refreshTabNames();
        updateBossBar();
        gameTask = Bukkit.getScheduler().runTaskTimer(plugin, this::gameTick, 1L, 1L);
    }

    private Location spawnSpot(Arena arena, World world, int index) {
        Location base = arena.effectiveSpawn(world);
        int[][] offsets = {
            {0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1},
            {-1, -1}, {1, -1}, {-1, 1}, {2, 0}, {-2, 0}, {0, 2}
        };
        int[] offset = offsets[index % offsets.length];
        Location candidate = base.clone().add(offset[0], 0, offset[1]);
        if (isSafeStandingSpot(candidate)) {
            return candidate;
        }
        return base;
    }

    private boolean isSafeStandingSpot(Location location) {
        World world = location.getWorld();
        if (world == null) {
            return false;
        }
        Location feet = location.clone();
        int blockY = feet.getBlockY();
        boolean ground = !world.getBlockAt(feet.getBlockX(), blockY - 1, feet.getBlockZ())
                .getType()
                .isAir();
        boolean feetFree = world.getBlockAt(feet.getBlockX(), blockY, feet.getBlockZ())
                .getType()
                .isAir();
        boolean headFree = world.getBlockAt(feet.getBlockX(), blockY + 1, feet.getBlockZ())
                .getType()
                .isAir();
        return ground && feetFree && headFree;
    }

    private void resetPlayerForGame(Player player, Location location) {
        player.setGameMode(GameMode.ADVENTURE);
        player.teleport(location);
        player.getInventory().clear();
        player.clearActivePotionEffects();
        player.setFireTicks(0);
        player.setFallDistance(0.0f);
        AttributeInstance maxHealth = player.getAttribute(Attribute.MAX_HEALTH);
        double health = maxHealth == null ? 20.0 : maxHealth.getValue();
        player.setHealth(health);
        player.setFoodLevel(20);
        player.setSaturation(20.0f);
        player.setExp(0.0f);
        player.setLevel(0);
    }

    private void gameTick() {
        if (state != State.RUNNING || arena == null) {
            cancelGameTask();
            return;
        }
        elapsedTicks++;

        for (UUID uuid : new ArrayList<>(alive)) {
            Player player = Bukkit.getPlayer(uuid);
            if (player == null || !player.isOnline()) {
                alive.remove(uuid);
                continue;
            }
            int blockY = player.getLocation().getBlockY();
            if (arena != null) {
                if (blockY < arena.maxY() + 1) {
                    leftTopLayer.add(uuid);
                }
                if (blockY <= arena.minY() + 1) {
                    stoodOnBottomLayer.add(uuid);
                }
            }
            if (player.getLocation().getY() < currentKillHeight) {
                eliminate(player, "game.elimination.fell");
                if (state != State.RUNNING) {
                    return;
                }
            }
        }
        if (alive.isEmpty() || (alive.size() == 1 && participants.size() > 1)) {
            debug("Round ending: alive=" + alive.size() + " participants=" + participants.size());
            finishRound();
            return;
        }
        if (elapsedTicks % 20 == 0) {
            debug("tick=" + elapsedTicks + " alive=" + alive.size() + " killHeight=" + currentKillHeight);
        }

        long maxTicks = settings.roundMaxSeconds() * 20L;
        if (elapsedTicks >= maxTicks) {
            Player highest = null;
            for (UUID uuid : alive) {
                Player player = Bukkit.getPlayer(uuid);
                if (player != null && player.isOnline()) {
                    if (highest == null
                            || player.getLocation().getY()
                                    > highest.getLocation().getY()) {
                        highest = player;
                    }
                }
            }
            forcedWinner = highest == null ? null : highest.getName();
            broadcast("game.time-up");
            finishRound();
            return;
        }

        if (settings.killHeightRiseSeconds() > 0
                && nextKillRiseTick != Integer.MAX_VALUE
                && !killHeightWarningSent
                && currentKillHeight < arena.maxY() + 2
                && elapsedTicks >= nextKillRiseTick - 60L) {
            killHeightWarningSent = true;
            int warningY = currentKillHeight + 1;
            sendTitleToAll(
                    messages.get("title.kill-height"),
                    messages.get("title.kill-height-subtitle", "y", String.valueOf(warningY)),
                    5,
                    30,
                    10);
            playSoundToAll(Sound.BLOCK_GLASS_BREAK, 0.8f);
        }
        if (elapsedTicks >= nextKillRiseTick) {
            // Players stand on top of the highest floor layer (maxY + 1), so the
            // rising kill height has to pass that to clear the top layer too.
            if (currentKillHeight < arena.maxY() + 2) {
                currentKillHeight++;
                broadcast("game.kill-height-rising", "y", String.valueOf(currentKillHeight));
            }
            killHeightWarningSent = false;
            nextKillRiseTick = settings.killHeightRiseSeconds() > 0
                    ? (int) elapsedTicks + settings.killHeightRiseSeconds() * 20
                    : Integer.MAX_VALUE;
        }

        int hunterWave = settings.huntersFor(participants.size());
        if (!hunterWarningSent && hunterWave > 0 && !huntersSpawned && settings.hunterDelaySeconds() > 0) {
            long spawnTick = settings.hunterDelaySeconds() * 20L;
            long warnTick = Math.max(0L, spawnTick - 200L);
            if (elapsedTicks >= warnTick) {
                hunterWarningSent = true;
                long secondsLeft = Math.max(0L, settings.hunterDelaySeconds() - elapsedTicks / 20L);
                broadcast("game.hunters-warning", "seconds", String.valueOf(secondsLeft));
                sendTitleToAll(
                        messages.get("title.hunters-soon"),
                        messages.get("title.hunters-soon-subtitle", "seconds", String.valueOf(secondsLeft)),
                        5,
                        30,
                        10);
                playSoundToAll(Sound.ENTITY_ICE_BALL_THROW, 1.0f);
            }
        }
        if (!huntersSpawned && hunterWave > 0 && elapsedTicks >= settings.hunterDelaySeconds() * 20L) {
            huntersSpawned = true;
            hunterSpawner.spawn(arena, hunterWave, false);
            broadcast("game.hunters-arrived", "hunter", settings.hunterType().name());
            playSoundToAll(Sound.ENTITY_ICE_BALL_BREAK, 0.9f);
        }
        int babyWave = settings.babyHuntersFor(participants.size());
        long babySpawnTick = (settings.hunterDelaySeconds() + (long) settings.hunterBabyDelaySeconds()) * 20L;
        if (!babyHuntersSpawned
                && settings.hunterBabyDelaySeconds() > 0
                && babyWave > 0
                && elapsedTicks >= babySpawnTick) {
            babyHuntersSpawned = true;
            hunterSpawner.spawn(arena, babyWave, true);
            broadcast(
                    "game.baby-hunters-arrived", "hunter", settings.hunterType().name());
        }
        if (elapsedTicks % 20 == 0) {
            hunterSpawner.tick(elapsedTicks, arena);
        }
        powerUpManager.tick(elapsedTicks, arena, alive);
        if (elapsedTicks % 10 == 0) {
            updateBossBar();
        }
        if (elapsedTicks % 5 == 0) {
            updateActionBars();
        }
    }

    private void updateActionBars() {
        if (state != State.RUNNING) {
            return;
        }
        Component separator = messages.get("actionbar.separator");
        for (UUID uuid : alive) {
            Player player = Bukkit.getPlayer(uuid);
            if (player == null || !player.isOnline()) {
                continue;
            }
            List<Component> parts = new ArrayList<>();
            parts.add(messages.get("actionbar.ice-balls", "amount", String.valueOf(countProjectiles(player))));
            long lightFeetTicks = powerUpManager.lightFeetRemainingTicks(player);
            if (lightFeetTicks > 0) {
                parts.add(messages.get("actionbar.light-feet", "seconds", formatSeconds(lightFeetTicks)));
            }
            long standhaftTicks = powerUpManager.standhaftRemainingTicks(player);
            if (standhaftTicks > 0) {
                parts.add(messages.get("actionbar.standhaft", "seconds", formatSeconds(standhaftTicks)));
            }
            Component line = Component.empty();
            for (int i = 0; i < parts.size(); i++) {
                if (i > 0) {
                    line = line.append(separator);
                }
                line = line.append(parts.get(i));
            }
            player.sendActionBar(line);
        }
    }

    private int countProjectiles(Player player) {
        int count = 0;
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && item.getType() == settings.projectileMaterial()) {
                count += item.getAmount();
            }
        }
        return count;
    }

    private static String formatSeconds(long ticks) {
        double seconds = Math.ceil(ticks / 2.0) / 10.0;
        return String.valueOf(seconds);
    }

    private void updateBossBar() {
        if (state == State.COUNTDOWN && settings.countdownSeconds() > 0) {
            float progress = Math.max(0.0f, Math.min(1.0f, countdownSecondsLeft / (float) settings.countdownSeconds()));
            bossBar.name(messages.get("bossbar.countdown", "seconds", String.valueOf(countdownSecondsLeft)));
            bossBar.progress(progress);
            bossBar.color(BossBar.Color.YELLOW);
        } else if (state == State.RUNNING) {
            long elapsedSeconds = elapsedTicks / 20L;
            long remainingSeconds = Math.max(0L, settings.roundMaxSeconds() - elapsedSeconds);
            float progress = settings.roundMaxSeconds() > 0
                    ? Math.max(0.0f, Math.min(1.0f, remainingSeconds / (float) settings.roundMaxSeconds()))
                    : 1.0f;
            List<Component> parts = new ArrayList<>();
            parts.add(messages.get("bossbar.time", "time", formatDuration(remainingSeconds)));
            parts.add(messages.get("bossbar.alive", "alive", String.valueOf(alive.size())));
            parts.add(messages.get("bossbar.kill-height", "y", String.valueOf(currentKillHeight)));
            int hunterWave = settings.huntersFor(participants.size());
            if (!huntersSpawned && hunterWave > 0) {
                long secondsUntil = Math.max(0L, settings.hunterDelaySeconds() - elapsedSeconds);
                parts.add(messages.get("bossbar.hunters-soon", "seconds", String.valueOf(secondsUntil)));
            } else if (hunterWave > 0) {
                parts.add(messages.get("bossbar.hunters-active", "count", String.valueOf(hunterSpawner.activeCount())));
            } else {
                parts.add(messages.get("bossbar.no-hunters"));
            }
            bossBar.name(joinParts(parts));
            bossBar.progress(progress);
            bossBar.color(alive.size() <= 2 ? BossBar.Color.RED : BossBar.Color.BLUE);
        } else {
            return;
        }
        showBossBarToViewers();
    }

    private void showBossBarToViewers() {
        for (UUID uuid : participants) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null && player.isOnline()) {
                player.showBossBar(bossBar);
            }
        }
        for (UUID uuid : externalSpectators) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null && player.isOnline()) {
                player.showBossBar(bossBar);
            }
        }
    }

    private Component joinParts(List<Component> parts) {
        Component result = Component.empty();
        Component separator = messages.get("bossbar.separator");
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) {
                result = result.append(separator);
            }
            result = result.append(parts.get(i));
        }
        return result;
    }

    private void hideBossBarFromAll() {
        for (UUID uuid : participants) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) {
                player.hideBossBar(bossBar);
            }
        }
        for (UUID uuid : externalSpectators) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) {
                player.hideBossBar(bossBar);
            }
        }
    }

    private void eliminate(Player player, String reasonKey) {
        if (!alive.remove(player.getUniqueId())) {
            return;
        }
        recordElimination(player, reasonKey);
        String reason = messages.plain(reasonKey);
        broadcast("game.eliminated-reason", "player", player.getName(), "reason", reason);
        powerUpManager.clearEffects(player);
        refreshTabNames();
        enterSpectator(player);
        int placement = placements.getOrDefault(player.getUniqueId(), alive.size() + 1);
        sendTitle(
                player,
                messages.get("title.eliminated"),
                messages.get("title.eliminated-subtitle", "reason", reason, "placement", String.valueOf(placement)),
                5,
                35,
                10);
        playSound(player, Sound.ENTITY_PLAYER_HURT, 0.7f);
        updateBossBar();
        if (alive.size() <= 1) {
            finishRound();
        }
    }

    private void recordElimination(Player player, String reasonKey) {
        UUID uuid = player.getUniqueId();
        eliminationReasons.put(uuid, reasonKey);
        survivalTicks.put(uuid, elapsedTicks);
        placements.put(uuid, alive.size() + 1);
        if ("game.elimination.fell".equals(reasonKey) && participants.size() > 1) {
            HitRecord hit = lastHits.get(uuid);
            if (hit != null && elapsedTicks - hit.tick() <= 120L) {
                stats.addElimination(hit.attacker(), nameOf(hit.attacker()));
            }
        }
    }

    public void recordThrow(Player player) {
        if (state != State.RUNNING || !alive.contains(player.getUniqueId())) {
            return;
        }
        threwThisRound.add(player.getUniqueId());
        stats.addThrow(player.getUniqueId(), player.getName());
    }

    public void recordPlayerHit(Player attacker, Player victim) {
        if (state != State.RUNNING || !alive.contains(victim.getUniqueId())) {
            return;
        }
        hitVictims.add(victim.getUniqueId());
        if (attacker.equals(victim) || !alive.contains(attacker.getUniqueId())) {
            return;
        }
        stats.addHit(attacker.getUniqueId(), attacker.getName());
        lastHits.put(victim.getUniqueId(), new HitRecord(attacker.getUniqueId(), elapsedTicks));
    }

    public void recordHunterHit(Player attacker, org.bukkit.entity.Entity hunter) {
        if (state != State.RUNNING || !alive.contains(attacker.getUniqueId())) {
            return;
        }
        lastHunterHits.put(hunter.getUniqueId(), new HitRecord(attacker.getUniqueId(), elapsedTicks));
    }

    public void notifyHunterFell(org.bukkit.entity.Entity hunter) {
        HitRecord hit = lastHunterHits.remove(hunter.getUniqueId());
        if (hit == null || elapsedTicks - hit.tick() > 120L) {
            return;
        }
        if (state != State.RUNNING || participants.size() <= 1) {
            return;
        }
        awardMedal(hit.attacker(), "hunter-slayer");
    }

    private String nameOf(UUID uuid) {
        Player online = Bukkit.getPlayer(uuid);
        if (online != null) {
            return online.getName();
        }
        return sessionNames.getOrDefault(uuid, uuid.toString());
    }

    private void awardMedal(UUID uuid, String medalKey) {
        stats.addMedal(uuid, nameOf(uuid), medalKey);
        Player player = Bukkit.getPlayer(uuid);
        if (player != null && player.isOnline()) {
            messages.send(player, "game.medal-earned", "medal", messages.plain("medals." + medalKey));
            playSound(player, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1.0f);
        }
    }

    private void recordRoundStats(@Nullable String winner) {
        if (participants.size() <= 1) {
            return;
        }
        UUID winnerUuid = null;
        if (winner != null) {
            for (UUID uuid : participants) {
                if (nameOf(uuid).equalsIgnoreCase(winner)) {
                    winnerUuid = uuid;
                    break;
                }
            }
        }
        for (UUID uuid : participants) {
            String name = nameOf(uuid);
            boolean won = uuid.equals(winnerUuid);
            long survived = survivalTicks.getOrDefault(uuid, elapsedTicks) / 20L;
            stats.addRound(uuid, name, won, survived);
        }
        if (winnerUuid != null) {
            if (!hitVictims.contains(winnerUuid)) {
                awardMedal(winnerUuid, "untouchable");
            }
            if (!leftTopLayer.contains(winnerUuid)) {
                awardMedal(winnerUuid, "top-floor");
            }
            if (!threwThisRound.contains(winnerUuid)) {
                awardMedal(winnerUuid, "peaceful");
            }
            if (stoodOnBottomLayer.contains(winnerUuid)) {
                awardMedal(winnerUuid, "underdog");
            }
        }
        stats.saveIfDirty();
    }

    private void enterSpectator(Player player) {
        if (player.getGameMode() != GameMode.SPECTATOR) {
            player.setGameMode(GameMode.SPECTATOR);
        }
        player.sendActionBar(Component.empty());
        giveSpectatorCompass(player);
        Player target = findSpectatorTarget(player, null);
        if (target != null) {
            viewSpectatorTarget(player, target);
        }
        messages.send(player, "game.spectating-alive", "alive", String.valueOf(alive.size()));
    }

    private void giveSpectatorCompass(Player player) {
        ItemStack compass = new ItemStack(Material.COMPASS);
        ItemMeta meta = compass.getItemMeta();
        meta.displayName(messages.get("spectator.compass").decoration(TextDecoration.ITALIC, false));
        meta.getPersistentDataContainer().set(compassKey, PersistentDataType.STRING, "1");
        compass.setItemMeta(meta);
        player.getInventory().setItem(0, compass);
    }

    public boolean isSpectatorCompass(@Nullable ItemStack item) {
        if (item == null || item.getType() != Material.COMPASS || !item.hasItemMeta()) {
            return false;
        }
        ItemMeta meta = item.getItemMeta();
        return meta != null && meta.getPersistentDataContainer().has(compassKey, PersistentDataType.STRING);
    }

    private void viewSpectatorTarget(Player viewer, Player target) {
        try {
            viewer.setSpectatorTarget(target);
        } catch (IllegalArgumentException exception) {
            viewer.teleport(target.getLocation());
        }
    }

    private @Nullable Player findSpectatorTarget(Player viewer, @Nullable String name) {
        List<Player> alivePlayers = onlineAlivePlayers();
        if (alivePlayers.isEmpty()) {
            return null;
        }
        if (name != null) {
            for (Player player : alivePlayers) {
                if (player.getName().equalsIgnoreCase(name)) {
                    return player;
                }
            }
            return null;
        }
        if (viewer.getSpectatorTarget() instanceof Player current && alivePlayers.contains(current)) {
            int index = alivePlayers.indexOf(current);
            return alivePlayers.get((index + 1) % alivePlayers.size());
        }
        Player nearest = null;
        double bestDistance = Double.MAX_VALUE;
        for (Player player : alivePlayers) {
            if (!player.getWorld().equals(viewer.getWorld())) {
                continue;
            }
            double distance = player.getLocation().distanceSquared(viewer.getLocation());
            if (distance < bestDistance) {
                bestDistance = distance;
                nearest = player;
            }
        }
        return nearest != null ? nearest : alivePlayers.get(0);
    }

    public void spectate(Player viewer, @Nullable String targetName) {
        if (state != State.RUNNING) {
            messages.send(viewer, "command.spectate-unavailable");
            return;
        }
        if (alive.contains(viewer.getUniqueId())) {
            messages.send(viewer, "command.spectate-self");
            return;
        }
        if (!participants.contains(viewer.getUniqueId()) && externalSpectators.add(viewer.getUniqueId())) {
            sessions.put(viewer.getUniqueId(), PlayerSession.capture(viewer));
            sessionNames.put(viewer.getUniqueId(), viewer.getName());
            saveSessions();
        }
        if (viewer.getGameMode() != GameMode.SPECTATOR) {
            viewer.setGameMode(GameMode.SPECTATOR);
        }
        giveSpectatorCompass(viewer);
        Player target = findSpectatorTarget(viewer, targetName);
        if (target == null) {
            messages.send(viewer, "command.spectate-no-target");
            return;
        }
        viewSpectatorTarget(viewer, target);
        messages.send(viewer, "command.spectate-switched", "player", target.getName());
        refreshTabNames();
        updateBossBar();
    }

    public void cycleSpectate(Player viewer) {
        if (state != State.RUNNING || alive.contains(viewer.getUniqueId())) {
            return;
        }
        Player target = findSpectatorTarget(viewer, null);
        if (target == null) {
            messages.send(viewer, "command.spectate-no-target");
            return;
        }
        viewSpectatorTarget(viewer, target);
        messages.send(viewer, "command.spectate-switched", "player", target.getName());
    }

    private void refreshTabNames() {
        for (UUID uuid : participants) {
            Player player = Bukkit.getPlayer(uuid);
            if (player == null) {
                continue;
            }
            NamedTextColor color;
            if (state == State.RUNNING) {
                color = alive.contains(uuid) ? NamedTextColor.GREEN : NamedTextColor.GRAY;
            } else {
                color = NamedTextColor.AQUA;
            }
            player.playerListName(Component.text(player.getName(), color));
        }
        for (UUID uuid : externalSpectators) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) {
                player.playerListName(Component.text(player.getName(), NamedTextColor.DARK_GRAY));
            }
        }
    }

    private void finishRound() {
        if (state != State.RUNNING) {
            return;
        }
        debug("finishRound: alive=" + alive.size() + " participants=" + participants.size() + " elapsedTicks="
                + elapsedTicks);
        cancelGameTask();
        state = State.RESETTING;
        arenaBorder.clear();
        hunterSpawner.removeAll();
        powerUpManager.stop();

        String winner = stopRequested ? null : forcedWinner;
        if (winner == null && !stopRequested && alive.size() == 1) {
            Player player = Bukkit.getPlayer(alive.iterator().next());
            if (player != null) {
                winner = player.getName();
            }
        }
        if (stopRequested) {
            broadcast("game.round-stopped");
            sendTitleToAll(messages.get("title.stopped"), Component.empty(), 5, 30, 10);
        } else if (winner != null) {
            broadcast("game.winner", "player", winner);
            sendTitleToAll(
                    messages.get("title.winner"), messages.get("title.winner-subtitle", "player", winner), 5, 60, 15);
            playSoundToAll(Sound.ENTITY_PLAYER_LEVELUP, 1.0f);
            Player winnerPlayer = Bukkit.getPlayerExact(winner);
            if (winnerPlayer != null && winnerPlayer.isOnline()) {
                spawnFireworks(winnerPlayer.getLocation());
            }
        } else {
            broadcast("game.no-winner");
            sendTitleToAll(messages.get("title.no-winner"), Component.empty(), 5, 40, 10);
        }
        if (!stopRequested) {
            recordRoundEnd(winner);
            recordRoundStats(winner);
        }
        sendRoundSummaries(stopRequested);
        refreshTabNames();
        hideBossBarFromAll();
        for (UUID uuid : participants) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null && player.isOnline() && player.getGameMode() != GameMode.SPECTATOR) {
                player.setGameMode(GameMode.SPECTATOR);
            }
        }
        if (arena == null) {
            completeReset();
            return;
        }
        try {
            arenaManager.reset(arena.name(), this::completeReset);
        } catch (IllegalArgumentException exception) {
            plugin.getLogger().severe("Could not reset CrackFall arena: " + exception.getMessage());
            completeReset();
        }
    }

    private void recordRoundEnd(@Nullable String winner) {
        List<Player> remaining = onlineAlivePlayers();
        remaining.sort(Comparator.comparingDouble(
                (Player player) -> -player.getLocation().getY()));
        Player winnerPlayer = null;
        if (winner != null) {
            for (Player player : remaining) {
                if (player.getName().equals(winner)) {
                    winnerPlayer = player;
                    break;
                }
            }
            if (winnerPlayer != null) {
                remaining.remove(winnerPlayer);
                remaining.add(0, winnerPlayer);
                placements.put(winnerPlayer.getUniqueId(), 1);
                survivalTicks.put(winnerPlayer.getUniqueId(), elapsedTicks);
                eliminationReasons.put(winnerPlayer.getUniqueId(), "game.fate.winner");
            }
        }
        int placement = 2;
        for (Player player : remaining) {
            if (placements.containsKey(player.getUniqueId())) {
                continue;
            }
            placements.put(player.getUniqueId(), placement++);
            survivalTicks.putIfAbsent(player.getUniqueId(), elapsedTicks);
            eliminationReasons.putIfAbsent(player.getUniqueId(), "game.fate.survived");
        }
    }

    private void sendRoundSummaries(boolean stopped) {
        for (UUID uuid : participants) {
            Player player = Bukkit.getPlayer(uuid);
            if (player == null || !player.isOnline()) {
                continue;
            }
            Integer placement = placements.get(uuid);
            String time = formatDuration(survivalTicks.getOrDefault(uuid, elapsedTicks) / 20L);
            String reasonKey = eliminationReasons.get(uuid);
            String fate;
            if (stopped) {
                fate = messages.plain("game.fate.stopped");
            } else if (reasonKey != null) {
                fate = messages.plain(reasonKey);
            } else {
                fate = messages.plain("game.fate.survived");
            }
            messages.send(
                    player,
                    "game.summary",
                    "placement",
                    placement == null ? "-" : String.valueOf(placement),
                    "time",
                    time,
                    "fate",
                    fate);
        }
    }

    private void completeReset() {
        debug("completeReset: restoring " + participants.size() + " participant(s)");
        hideBossBarFromAll();
        state = State.WAITING;
        arena = null;
        alive.clear();
        elapsedTicks = 0;
        forcedWinner = null;
        stopRequested = false;
        arenaBorder.clear();
        hunterSpawner.removeAll();
        powerUpManager.stop();
        restoreParticipants(true);
        restoreExternalSpectators();
        placements.clear();
        eliminationReasons.clear();
        survivalTicks.clear();
    }

    private void restoreParticipants(boolean notifyRoundFinished) {
        for (UUID uuid : new ArrayList<>(participants)) {
            participants.remove(uuid);
            PlayerSession session = sessions.remove(uuid);
            sessionNames.remove(uuid);
            Player player = Bukkit.getPlayer(uuid);
            if (player != null && session != null) {
                session.restore(player);
                player.playerListName(null);
                if (notifyRoundFinished) {
                    messages.send(player, "game.round-finished");
                }
            }
        }
        saveSessions();
    }

    private void restoreExternalSpectators() {
        for (UUID uuid : new ArrayList<>(externalSpectators)) {
            externalSpectators.remove(uuid);
            PlayerSession session = sessions.remove(uuid);
            sessionNames.remove(uuid);
            Player player = Bukkit.getPlayer(uuid);
            if (player != null && session != null) {
                session.restore(player);
                player.playerListName(null);
                messages.send(player, "game.round-finished");
            }
        }
        saveSessions();
    }

    public void leave(Player player) {
        UUID uuid = player.getUniqueId();
        if (!participants.remove(uuid)) {
            messages.send(player, "game.not-in-game");
            return;
        }
        boolean wasAlive = alive.remove(uuid);
        powerUpManager.clearEffects(player);
        player.hideBossBar(bossBar);
        PlayerSession session = sessions.remove(uuid);
        sessionNames.remove(uuid);
        if (session != null) {
            session.restore(player);
            player.playerListName(null);
            messages.send(player, "game.left");
        }
        saveSessions();
        refreshTabNames();

        if (state == State.COUNTDOWN && !forcedStart && participants.size() < settings.requiredPlayers()) {
            cancelCountdown();
            state = State.WAITING;
            broadcast("game.countdown-cancelled");
        }
        if (state == State.RUNNING && wasAlive) {
            broadcast("game.left-round", "player", player.getName());
            if (alive.size() <= 1) {
                finishRound();
                return;
            }
        }
        if (state == State.WAITING && participants.isEmpty()) {
            arena = null;
        } else if (state == State.COUNTDOWN && participants.isEmpty()) {
            cancelCountdown();
            state = State.WAITING;
            arena = null;
        }
    }

    public void handleQuit(Player player) {
        UUID uuid = player.getUniqueId();
        if (participants.contains(uuid)) {
            leave(player);
        } else if (sessions.containsKey(uuid)) {
            externalSpectators.remove(uuid);
            PlayerSession session = sessions.remove(uuid);
            sessionNames.remove(uuid);
            if (session != null) {
                session.restore(player);
            }
            player.playerListName(null);
            saveSessions();
        }
    }

    public void handleJoin(Player player) {
        UUID uuid = player.getUniqueId();
        PlayerSession session = sessions.get(uuid);
        if (session != null && !participants.contains(uuid)) {
            externalSpectators.remove(uuid);
            session.restore(player);
            player.playerListName(null);
            sessions.remove(uuid);
            sessionNames.remove(uuid);
            saveSessions();
            messages.send(player, "game.session-restored");
        }
    }

    public void handleDeath(Player player) {
        if (!participants.contains(player.getUniqueId()) || state != State.RUNNING) {
            return;
        }
        if (alive.remove(player.getUniqueId())) {
            recordElimination(player, "game.elimination.died");
            powerUpManager.clearEffects(player);
            broadcast("game.eliminated", "player", player.getName());
            refreshTabNames();
            if (alive.size() <= 1) {
                finishRound();
            }
        }
    }

    public void handleRespawn(Player player) {
        if (!participants.contains(player.getUniqueId())) {
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (participants.contains(player.getUniqueId()) && player.isOnline() && state == State.RUNNING) {
                enterSpectator(player);
            }
        });
    }

    public @Nullable Location respawnLocation(Player player) {
        if (arena == null || !participants.contains(player.getUniqueId())) {
            return null;
        }
        World world = Bukkit.getWorld(arena.worldName());
        return world == null ? null : arena.effectiveSpawn(world);
    }

    public void shutdown() {
        cancelCountdown();
        cancelGameTask();
        hideBossBarFromAll();
        arenaBorder.clear();
        hunterSpawner.removeAll();
        powerUpManager.stop();
        for (UUID uuid : new ArrayList<>(externalSpectators)) {
            externalSpectators.remove(uuid);
            PlayerSession session = sessions.remove(uuid);
            sessionNames.remove(uuid);
            Player player = Bukkit.getPlayer(uuid);
            if (player != null && player.isOnline() && session != null) {
                session.restore(player);
                player.playerListName(null);
            }
        }
        for (UUID uuid : new ArrayList<>(participants)) {
            ParticipantRestore restore = new ParticipantRestore(uuid);
            restore.apply();
        }
        participants.clear();
        alive.clear();
        state = State.WAITING;
        arena = null;
        saveSessions();
        stats.saveIfDirty();
    }

    private final class ParticipantRestore {
        private final UUID uuid;

        private ParticipantRestore(UUID uuid) {
            this.uuid = uuid;
        }

        private void apply() {
            PlayerSession session = sessions.remove(uuid);
            sessionNames.remove(uuid);
            Player player = Bukkit.getPlayer(uuid);
            if (player != null && player.isOnline() && session != null) {
                session.restore(player);
                player.playerListName(null);
            }
        }
    }

    private void cancelGameTask() {
        if (gameTask != null) {
            gameTask.cancel();
            gameTask = null;
        }
    }

    private void debug(String message) {
        if (settings.debug()) {
            plugin.getLogger().info("[DEBUG] " + message);
        }
    }

    private void broadcast(String key, String... placeholders) {
        for (UUID uuid : participants) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null && player.isOnline()) {
                player.sendMessage(messages.chat(key, placeholders));
            }
        }
    }

    private void sendTitle(Player player, Component title, Component subtitle, int fadeIn, int stay, int fadeOut) {
        player.showTitle(Title.title(
                title,
                subtitle,
                Title.Times.times(
                        Duration.ofMillis(fadeIn * 50L),
                        Duration.ofMillis(stay * 50L),
                        Duration.ofMillis(fadeOut * 50L))));
    }

    private void sendTitleToAll(Component title, Component subtitle, int fadeIn, int stay, int fadeOut) {
        for (UUID uuid : participants) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null && player.isOnline()) {
                sendTitle(player, title, subtitle, fadeIn, stay, fadeOut);
            }
        }
        for (UUID uuid : externalSpectators) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null && player.isOnline()) {
                sendTitle(player, title, subtitle, fadeIn, stay, fadeOut);
            }
        }
    }

    private void playSound(Player player, Sound sound, float pitch) {
        player.playSound(player.getLocation(), sound, SoundCategory.MASTER, 1.0f, pitch);
    }

    private void playSoundToAll(Sound sound, float pitch) {
        for (UUID uuid : participants) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null && player.isOnline()) {
                playSound(player, sound, pitch);
            }
        }
        for (UUID uuid : externalSpectators) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null && player.isOnline()) {
                playSound(player, sound, pitch);
            }
        }
    }

    private void spawnFireworks(Location center) {
        World world = center.getWorld();
        if (world == null) {
            return;
        }
        for (int i = 0; i < 3; i++) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> launchFirework(center), i * 12L);
        }
    }

    private void launchFirework(Location center) {
        World world = center.getWorld();
        if (world == null || !world.isChunkLoaded(center.getBlockX() >> 4, center.getBlockZ() >> 4)) {
            return;
        }
        Location location = center.clone()
                .add(
                        (random.nextDouble() - 0.5) * 4.0,
                        1.5 + random.nextDouble() * 2.0,
                        (random.nextDouble() - 0.5) * 4.0);
        Firework firework = world.spawn(location, Firework.class);
        FireworkMeta meta = firework.getFireworkMeta();
        meta.addEffect(FireworkEffect.builder()
                .withColor(Color.AQUA, Color.WHITE, Color.BLUE)
                .withFade(Color.YELLOW)
                .with(random.nextBoolean() ? FireworkEffect.Type.BALL_LARGE : FireworkEffect.Type.BALL)
                .withFlicker()
                .withTrail()
                .build());
        meta.setPower(0);
        firework.setFireworkMeta(meta);
    }

    private void loadSessions() {
        File file = sessionsFile();
        if (!file.exists()) {
            return;
        }
        YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        for (String key : config.getKeys(false)) {
            try {
                UUID uuid = UUID.fromString(key);
                ConfigurationSection section = config.getConfigurationSection(key);
                if (section == null) {
                    continue;
                }
                PlayerSession session = PlayerSession.load(section);
                if (session != null) {
                    sessions.put(uuid, session);
                    sessionNames.put(uuid, section.getString("name", key));
                }
            } catch (IllegalArgumentException exception) {
                plugin.getLogger().warning("Ignoring invalid CrackFall session key: " + key);
            }
        }
    }

    private void saveSessions() {
        YamlConfiguration config = new YamlConfiguration();
        for (Map.Entry<UUID, PlayerSession> entry : sessions.entrySet()) {
            String key = entry.getKey().toString();
            ConfigurationSection section = config.createSection(key);
            section.set("name", sessionNames.getOrDefault(entry.getKey(), key));
            entry.getValue().store(section);
        }
        try {
            File folder = plugin.getDataFolder();
            if (!folder.exists() && !folder.mkdirs()) {
                plugin.getLogger().warning("Could not create plugin data folder " + folder);
            }
            config.save(sessionsFile());
        } catch (IOException exception) {
            plugin.getLogger().severe("Could not save sessions.yml: " + exception.getMessage());
        }
    }

    private File sessionsFile() {
        return new File(plugin.getDataFolder(), "sessions.yml");
    }
}
