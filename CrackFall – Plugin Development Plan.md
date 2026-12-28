# CrackFall – Plugin Development Plan

Nov 27, 2026 · @Fafa plays

## Concept and rules

CrackFall is a last-player-standing arena game: the floor cracks under you, and the last one above the kill height wins.

| Rule | Starting value (tune in playtests) |
| --- | --- |
| Players | 2–12 |
| Floors | 3 layers of Brittle Ice, 6 blocks apart |
| Elimination | Falling below the arena's minimum Y |
| Weapon | Ice Balls for knockback, no health loss |
| Hunters | 2 Frostbites after 60 seconds; they don't crack the ice |
| Power-ups | Extra Ice Balls, leather armor, 5 seconds of "light feet" (broken blocks under you reappear) |

**Version 1.0** includes one game mode, multiple saved arenas, join and leave, countdown, spectating and automatic reset. Stats, rewards, parties and cross-server play come later.

## Before the release

Build the whole game loop on Paper 26.3 now, so only the new content is left for 26.4. Paper's [project setup guide](https://docs.papermc.io/paper/dev/project-setup/) uses Gradle (Kotlin DSL) and Java 25.

```kotlin
plugins { java }

repositories {
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:26.3.build.+")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}
```

`src/main/resources/plugin.yml`:

```yaml
name: CrackFall
version: 0.1.0
main: dev.vwtfafa.crackfall.CrackFallPlugin
api-version: '26.3'
commands:
  crackfall:
    description: CrackFall minigame
permissions:
  crackfall.admin:
    default: op
```

- [ ] Create the project and a Git repository
- [ ] Set up a local Paper 26.3 test server
- [ ] Try the Frostbite and Brittle Ice idea without code in the 26.4 pre-release
- [ ] Decide whether the playtest is fun enough to continue

## Technical design

Keep everything version-specific behind small interfaces and config values. A round moves through WAITING → COUNTDOWN → RUNNING → RESETTING, then back to WAITING.

| Class | Job | Bukkit/Paper hooks |
| --- | --- | --- |
| `ArenaManager` | Create, save and load arenas | YAML config |
| `Game` | State, players, timers | Scheduler |
| `PlayerSession` | Save and restore inventory, location, game mode | Join, quit, death events |
| `ArenaResetter` | Snapshot `BlockData`, restore about 500 blocks per tick | Repeating task |
| `FloorBreaker` | Simulated breaking on 26.3, vanilla behaviour on 26.4 | `PlayerMoveEvent` |
| `CombatListener` | Knockback without health loss | `ProjectileHitEvent`, `EntityDamageEvent` |
| `HunterSpawner` | Spawn and remove hunters (Zombies as stand-ins) | `World#spawnEntity` |
| `PowerUpManager` | Spawn and apply power-ups | Pickup event |

**Commands:** `/crackfall create|setspawn|setlobby|save` for admins, `/crackfall join|leave|start` for games.

**Config:** `floor-material`, `projectile`, `hunter-type`, `hunter-delay`, `min-players`, `blocks-per-tick`. Resolve names at startup and log a clear error for unknown ones.

## Milestones

Each milestone ends with something you can test. M1–M4 work on 26.3; M5 needs Paper for 26.4.

### M1 – Arenas

- [ ] Admin commands and region selection
- [ ] Save and load arenas across restarts
- [ ] Block snapshot and batched reset

### M2 – Game loop

- [ ] Join, leave, countdown, start
- [ ] Elimination, spectating, winner message
- [ ] Restore players after quit, crash or server stop

### M3 – Floor and combat

- [ ] Simulated floor breaking with a short delay
- [ ] Snowballs as placeholder Ice Balls with knockback
- [ ] Block building, item drops and damage inside games

### M4 – Hunters and power-ups

- [ ] Zombie hunters that target active players only
- [ ] Three power-ups
- [ ] Playtest with at least 3 people

### M5 – Switch to 26.4

- [ ] Use Brittle Ice, Ice Balls and Frostbites
- [ ] Turn off simulated breaking
- [ ] Retune timings and release 1.0

## Release day, testing and risks

Mojang had given no release date as of November 25; [Pre-Release 1](https://gamingroute.com/minecraft-26-4-snapshots/) came out on November 24. Start M5 once a Paper 26.4 build exists, even an experimental one, and test on a copy of your server.

1. Check [PaperMC news](https://papermc.io/news/) and back up the server.
2. Change the dependency and `api-version` to the 26.4 values Paper publishes.
3. Compile and fix errors and deprecation warnings.
4. Look up the real API names for Brittle Ice, Ice Balls, Frostbite and Freezing.
5. Update the config values and run the tests below.

- [ ] Brittle Ice cracks at a playable speed, and Frostbites don't break it
- [ ] Reset removes water, items, projectiles and mobs
- [ ] Disconnects during every game state restore the player
- [ ] Frostbite attacks and Freezing cause no unwanted deaths
- [ ] Leather armor behaves as intended as a power-up
- [ ] Server tick time stays stable during reset with 12 players

| Risk | Fallback |
| --- | --- |
| Paper 26.4 arrives late | Release a 26.3 version with simulated breaking |
| New content lacks API constants at first | Wait for a newer build; keep stand-ins |
| Vanilla cracking feels too fast or slow | Keep simulated breaking as a config option |
| Frostbites are unfair | Fewer hunters, later spawn, or disable them |
| Planned [Paper config merge](https://papermc.io/news/) changes server settings | Recheck your test server config |
