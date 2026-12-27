# AntiSeedCracker

Stealth world-seed protection and server configuration auditor for Paper, Purpur, Folia, Leaf, and Canvas `26.1`-`26.4.1` (Java 25).

[![Modrinth](https://img.shields.io/modrinth/v/gQUW81Bf?label=Modrinth&color=00AF5C)](https://modrinth.com/project/gQUW81Bf)
[![bStats Servers](https://img.shields.io/bstats/servers/32378?color=1E88E5)](https://bstats.org/plugin/bukkit/AntiSeedCracker/32378)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

## Why AntiSeedCracker?

Modern seed-cracking tools (`SeedCrackerX`, `CrackerEngine`, GPU lattice solvers) do not rely on `/seed`. They reconstruct world seeds from:
- Enchanting table RNG state (`xpSeed` and `WINDOW_PROPERTY` ID 3)
- Chest and Trial Chambers Vault loot-order RNG (including breaking unopened chests directly)
- Login/respawn `hashedSeed` packets (MC `26.1`-`26.3`)
- Vanilla structure salts and Paper `feature-seeds` / `slime-chunk-seed` misconfigurations
- Rapid multi-structure reconnaissance flights and Cartographer/Buried Treasure explorer maps (including maps stored inside Bundles, Shulker Boxes, cursor drags, and held equipment)

AntiSeedCracker hardens these surfaces with **zero friction for normal Survival gameplay** by default.

## Core Protections

| Feature | Default | Notes |
| --- | --- | --- |
| **Dimension-group stealth `hashedSeed` spoofing** | Enabled | Persists a 256-bit `secret.key` and derives per-dimension-group `HMAC-SHA256` fake `hashedSeed`s: vanilla Overworld/Nether/End triplets share one restart-stable seed while independent Multiverse worlds get distinct seeds (`26.1`-`26.3`; auto-skips on `26.4+`). |
| **Netty-Native Enchantment RNG + Window Mask** | Enabled | Randomizes enchanting table RNG via `ThreadLocal<SecureRandom>` and tracks exact open Enchanting Table `containerId` directly on the Netty pipeline (`OPEN_WINDOW`/`WINDOW_PROPERTY`/`CLOSE_WINDOW`, handling the MC `26.4` `minecraft:jukebox` menu ID shift from `13` to `14`), eliminating Bukkit-to-Netty race leaks while never touching Furnace, Smoker, Blast Furnace, or Beacon property ID 3. |
| **Chest & Vault Loot-Order RNG Shuffle** | Enabled | Shuffles loot order on `LootGenerateEvent` (including axe-broken chests with null `InventoryHolder`) and `BlockDispenseLootEvent` (Trial Chambers Vaults and Trial Spawners) without altering item drops. |
| **Brigadier & AsyncTabComplete Hardening** | Enabled | Blocks `/seed`, `/getseed`, `/worldseed`, extra plugin aliases, `/execute ... run ...`, and `/return run ...` chains (including namespaced `minecraft:` variants) and strips blocked/admin completions across both `TabCompleteEvent` and Paper's `AsyncTabCompleteEvent`. |
| **Worldgen Config Auditor (`/asc audit`)** | Enabled | Audits `spigot.yml`, `config/paper-world-defaults.yml`, `config/paper-global.yml` (item obfuscation ESP advisory), per-dimension `world/dimensions/minecraft/*/paper-world.yml` (`feature-seeds.features` verification for Paper `26.4` bug `#14587`), and `server.properties` `level-seed` entropy. |
| **Structure Recon Monitor** | Enabled | Alert-only staff monitor combining SeedCrackerX information-gain bit weights, path straightness with cardinal/diagonal highway discounting, held Explorer Map / Eye of Ender discounting, teleport/jump guards, and Nether roof exclusion (`Y >= 128`). |
| **Flat-File Audit Log (`/asc stats`, `/asc logs`)** | Enabled | Daily TSV logs under `plugins/AntiSeedCracker/logs/` written on a single async daemon thread with bounded tail-reading and automatic retention pruning. |
| **8-Channel Explorer Map Scrubber** | Opt-in (`false`) | Scrubs structure markers across `MAP_DATA`, `SET_SLOT`, `WINDOW_ITEMS`, `SET_CURSOR_ITEM`, `SET_PLAYER_INVENTORY`, `MERCHANT_OFFERS`, `ENTITY_METADATA`, and `ENTITY_EQUIPMENT`, covering MC `26.3+` distinct explorer map items and recursive `BUNDLE_CONTENTS` / `CONTAINER` (Shulker) scrubbing. |
| **End Spikes / End Cities / Eye of Ender / Slime** | Opt-in (`false`) | Optional hardcore world-altering layers for servers that want maximum deterrence. |

## Requirements

- **Server**: Paper, Purpur, Folia, Leaf, or Canvas `26.1`-`26.4.1`
- **Java**: Java 25+
- **Dependencies**: None (PacketEvents `2.15.1` and bStats `3.2.1` are shaded and relocated)

## Commands & Permissions

- `/asc audit` (`antiseedcracker.admin.status`) - Audit `spigot.yml`, Paper `26.1`-`26.4.1` defaults, per-dimension `feature-seeds`, `paper-global.yml`, and `level-seed`
- `/asc generate-salts [paper|spigot]` (`antiseedcracker.admin.status`) - Print SecureRandom structure salts in Paper `26.4+` (`paper-world-defaults.yml`) or legacy `spigot.yml` format
- `/asc status` / `/asc stats` / `/asc logs [1-50]` / `/asc info` (`antiseedcracker.admin.status`)
- `/asc reload` / `/asc toggle <feature> [true|false]` (`antiseedcracker.admin.manage`)
- Staff alerts: `antiseedcracker.alerts`

## Building from Source

```bash
mvn clean package
```

The shaded plugin JAR is written to `target/AntiSeedCracker-5.4.0.jar`.

## License

MIT. See [LICENSE](LICENSE).
