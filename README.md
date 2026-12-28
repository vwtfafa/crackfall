# CrackFall

<!-- social:start -->
<p align="center">
  <a href="https://x.com/vwtfafa"><img alt="Follow on X" src="https://img.shields.io/badge/X-@vwtfafa-000000?logo=x&logoColor=white"></a>
  <a href="https://bsky.app/profile/vwtfafa.bsky.social"><img alt="Follow on Bluesky" src="https://img.shields.io/badge/Bluesky-@vwtfafa-0285FF?logo=bluesky&logoColor=white"></a>
  <a href="https://mastodon.gamedev.place/@vwtfafa"><img alt="Follow on Mastodon" src="https://img.shields.io/badge/Mastodon-@vwtfafa-6364FF?logo=mastodon&logoColor=white"></a>
  <a href="https://modrinth.com/user/vwtfafa"><img alt="Modrinth" src="https://img.shields.io/badge/Modrinth-vwtfafa-00AF5C?logo=modrinth&logoColor=white"></a>
  <a href="https://vwtfafa.github.io"><img alt="Website" src="https://img.shields.io/badge/Website-vwtfafa.github.io-2EA44F?logo=googlechrome&logoColor=white"></a>
</p>
<!-- social:end -->

A last-player-standing arena for Paper. The floor cracks under you, blocks fall,
and the last player above the kill height wins.

> **Status:** 1.0.0 on Paper 26.4.1 — uses vanilla Brittle Ice, Ice Balls and
> Frostbites. Playtests welcome — see
> [`CrackFall - Plugin Development Plan.md`](./CrackFall%20-%20Plugin%20Development%20Plan.md).

## Concept

- Arena floor degrades over time: **solid → cracked → gone**
- Cracks spread from player movement, not a fixed timer
- Kill height rises as the arena collapses
- No kits, no shop, no upgrades — positioning and nerve only
- Target round length: 3–5 minutes

## Requirements

- Java 25
- Paper 26.4.1

## Commands

- Players: `/crackfall join [arena]`, `/crackfall leave`
- Admins (`crackfall.admin`): `/crackfall create <name>`, `pos1`, `pos2`, `setspawn [arena]`, `setlobby`, `save`, `reset <arena>`, `start`

Build arenas from **Brittle Ice** layers; hunters spawn as **Frostbites** and players
throw **Ice Balls**. Timings, counts and knockback are configurable in `config.yml`.

## Build

```bash
./gradlew build
```

The plugin lands in `build/libs/`.

## Contributing

Playtesters welcome — especially people who run minigame servers or events.
Open an issue with what you observed: round length, pacing, and where players
fell "unfairly".
