# AntiSeedCracker

World-seed protection, Anti-ESP hardening, runtime checks, and config auditing for **Minecraft `1.21.0`–`26.4.1`** across **Paper, Purpur, Folia, Leaf, Canvas, Spigot, CraftBukkit, and Sponge** (Java 21+).

[![CI](https://github.com/SunsetRQ7/AntiSeedCracker/actions/workflows/build.yml/badge.svg?branch=main)](https://github.com/SunsetRQ7/AntiSeedCracker/actions/workflows/build.yml)
[![Modrinth](https://img.shields.io/modrinth/v/gQUW81Bf?label=Modrinth&color=00AF5C)](https://modrinth.com/project/gQUW81Bf)
[![bStats Servers](https://img.shields.io/bstats/servers/32378?color=1E88E5)](https://bstats.org/plugin/bukkit/AntiSeedCracker/32378)
[![License: GPL-3.0-only](https://img.shields.io/badge/License-GPL--3.0--only-blue.svg)](LICENSE)

Author: `SunsetRQ7_`

## Overview

Modern seed-cracking and coordinate tools (`SeedCrackerX`, Meet-in-the-Middle structure solvers, `Bedrock Seedcracker`, sound locators) do not need `/seed`. They recover world seeds and player positions from:
- Enchanting table RNG state (`xpSeed` and window property 3)
- Chest and Trial Chambers Vault loot-order RNG, including breaking unopened chests
- Login and respawn `hashedSeed` packets on `1.21.0`–`26.3` (removed natively in `26.4+`)
- Global Wither, Ender Dragon, End Portal, and distant thunder sound coordinates
- Default structure salts, Paper `feature-seeds` / `slime-chunk-seed` values (including Paper `26.4` issue `#14587`), and vanilla bedrock patterns
- Multi-structure recon flights and explorer maps
- Client-side Health, Potion, Equipment, Shelf, and Container ESP mods

AntiSeedCracker closes these leaks while keeping vanilla Survival gameplay intact by default. World-altering features are opt-in so you can enable only what fits your server. See [ARCHITECTURE.md](docs/ARCHITECTURE.md) for the thread model and [THREAT_MODEL.md](docs/THREAT_MODEL.md) for threat boundaries.

## Downloads (Two Universal JARs)

- **`AntiSeedCracker-6.7.0-Bukkit.jar`** — Drop into `plugins/` on Paper, Purpur, Folia, Leaf, Canvas, Spigot, or CraftBukkit (`1.21.0`–`26.4.1`). No extra dependencies needed (`PacketEvents 2.15.1`, `Adventure 4.26.1`, and `bStats 3.2.1` are shaded and relocated).
- **`AntiSeedCracker-6.7.0-Sponge.jar`** — Drop into `mods/` on SpongeVanilla / SpongeForge (`SpongeAPI 12`–`22`, MC `1.21.0`–`26.4.1`). Requires `PacketEvents` for Sponge (`2.15.0+`).

## Protections

| Feature | Default | Notes |
| --- | --- | --- |
| Live Runtime Verifier (`/asc verify`) | Enabled | Runs non-destructive in-memory checks (`<10ms`) against active listeners and packet transforms (`PASS`, `NATIVE`, `WARNING`, `FAIL`, `OPT-IN`). |
| Anti-ESP Shield | Enabled | Masks other players' health with per-entity jitter (preserving `0.0f` death), scrambles potion amplifiers and durations into `[220, 960]` ticks, strips absorption/air-ticks, clamps equipment counts, scrubs lodestone/shulker/bundle metadata and block-entity NBT (including nested shelf display items on `26.4.1`), and preserves elytra damage for broken-elytra textures. |
| Structure Recon Monitor (`/asc inspect`) | Enabled | Alert-only (never auto-bans). Tracks multi-structure hopping and chest/block interactions to flag slow or fast seed-cracking runs without false positives on normal Elytra travel. |
| Global Sound & Thunder Shield | Enabled | Masks Wither (`1023`), Ender Dragon (`1028`), End Portal (`1038`), distant raid horns, and distant thunder (`>128m`) origins while randomizing distant thunder `seed` and `pitch`. |
| Dimension-Group `hashedSeed` Spoofing | Enabled | Persists a 256-bit `secret.key` and derives per-dimension-group `HMAC-SHA256` fake `hashedSeed` values on `1.21.0`–`26.3` (reports `NATIVE` and skips on `26.4+`). |
| Enchantment RNG + Window Mask | Enabled | Randomizes `xpSeed` on `PrepareItemEnchantEvent` and masks `OPEN_WINDOW`/`WINDOW_PROPERTY`/`CLOSE_WINDOW` packets by container ID. |
| Chest & Vault Loot-Order Shuffle | Enabled | Shuffles loot order on `LootGenerateEvent` and `BlockDispenseLootEvent` without changing dropped items. |
| Stealth Brigadier & Tab-Complete | Enabled | Unwraps `/execute ... run ...` and `/return run ...` chains, hides blocked commands from tab-complete, and replies with vanilla unknown-command messages in stealth mode. |
| Worldgen & Bedrock Auditor (`/asc audit`) | Enabled | Checks `spigot.yml`, `config/paper-world-defaults.yml`, `config/paper-global.yml`, per-dimension `feature-seeds`, `level-seed` entropy, Paper item-obfuscation overlaps, and bedrock datapacks. Includes `/asc generate-bedrock-datapack` and `/asc generate-salts`. |
| Diagnostic Report (`/asc report`) | Enabled | Async, rate-limited HTML + JSON export. Strips world seeds, `secret.key`, IPs, OS paths, player PII, and raw logs. |
| Explorer Map Scrubber | Opt-in (`false`) | Scrubs structure markers (including `26.3+` Abandoned Camp maps) across 8 packet channels with recursive Bundle/Shulker inspection. |
| End Spikes / End Cities / Eye of Ender | Opt-in (`false`) | Shuffles End pillar heights (preserving iron cages), replaces End City glass, or redirects Eyes of Ender to restart-stable fake strongholds. |
| Slime Chunk Obfuscation | Opt-in (`false`) | Cancels underground natural slime spawns (`Y < 40`) while leaving swamp spawns untouched. |

## Requirements

- **Server**: Paper, Purpur, Folia, Leaf, Canvas, Spigot, CraftBukkit, or Sponge (`1.21.0`–`26.4.1`)
- **Java**: Java 21+ (Java 25+ for MC `26.1+`)
- **Dependencies**: None on Bukkit/Paper/Folia; `PacketEvents` (Sponge) on Sponge servers

## Commands & Permissions

- `/asc verify` (`antiseedcracker.admin.verify`) — Run live checks on active protection layers
- `/asc status [core|esp|worldgen|monitors]` (`antiseedcracker.admin.status`) — Compact status overview with clickable toggle pills
- `/asc audit` (`antiseedcracker.admin.status`) — Audit server configs, item-obfuscation overlaps, and bedrock datapacks
- `/asc toggle <feature> [true|false]` (`antiseedcracker.admin.manage`) — Toggle any layer live with one-click Undo
- `/asc inspect <player>` (`antiseedcracker.admin.inspect`) — Plain-English summary of a player's structure-visit activity
- `/asc report` (`antiseedcracker.admin.report`) — Export sanitized HTML + JSON diagnostic bundle
- `/asc generate-salts [paper|spigot]` (`antiseedcracker.admin.status`) — Generate random structure salts
- `/asc generate-bedrock-datapack [world]` (`antiseedcracker.admin.manage`) — Generate a unique bedrock hardening datapack
- `/asc logs [page]` / `/asc stats` / `/asc info` / `/asc help [page]` (`antiseedcracker.admin.status`)
- `/asc reload` (`antiseedcracker.admin.manage`) — Reload config and restart listeners
- Staff alerts: `antiseedcracker.alerts`

## Building from Source

```bash
./gradlew clean check assemble --no-daemon
```

Output JARs:
- `bukkit/build/libs/AntiSeedCracker-6.7.0-Bukkit.jar`
- `sponge/build/libs/AntiSeedCracker-6.7.0-Sponge.jar`

## License

GPL-3.0-only (GNU General Public License v3.0 only, no later editions). See [LICENSE](LICENSE).
