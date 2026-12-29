# AntiSeedCracker

World-seed protection, live runtime verification, public API, and config auditing for Paper, Purpur, Folia, Leaf, and Canvas `26.1`-`26.4.1` (Java 25).

[![CI](https://github.com/SunsetRQ7/AntiSeedCracker/actions/workflows/build.yml/badge.svg?branch=main)](https://github.com/SunsetRQ7/AntiSeedCracker/actions/workflows/build.yml)
[![Modrinth](https://img.shields.io/modrinth/v/gQUW81Bf?label=Modrinth&color=00AF5C)](https://modrinth.com/project/gQUW81Bf)
[![bStats Servers](https://img.shields.io/bstats/servers/32378?color=1E88E5)](https://bstats.org/plugin/bukkit/AntiSeedCracker/32378)
[![License: GPL-3.0-only](https://img.shields.io/badge/License-GPL--3.0--only-blue.svg)](LICENSE)

Author: `SunsetRQ7_`

## Overview

Modern seed-cracking and coordinate-exploit tools (`SeedCrackerX`, `Nether_Bedrock_Cracker`, `Meteor SoundLocator`, GPU lattice solvers) do not rely on `/seed`. They recover world seeds and player locations from:
- Enchanting table RNG state (`xpSeed` and `WINDOW_PROPERTY` ID 3)
- Chest and Trial Chambers Vault loot-order RNG, including breaking unopened chests
- Login and respawn `hashedSeed` packets on MC `26.1`-`26.3` (removed by Mojang in `26.4+`)
- Global Wither, Ender Dragon, and End Portal sound coordinates plus distant lightning thunder
- Vanilla structure salts, Paper `feature-seeds` / `slime-chunk-seed` misconfigurations (including Paper `26.4` bug `#14587`), and vanilla bedrock `material_rule` patterns
- Fast multi-structure recon flights and Cartographer, Buried Treasure, or Abandoned Camp explorer maps

AntiSeedCracker closes these leaks while leaving normal Survival gameplay intact. See [ARCHITECTURE.md](docs/ARCHITECTURE.md) for the Folia/Netty thread model and [THREAT_MODEL.md](docs/THREAT_MODEL.md) for the threat analysis and test methodology.

## Protections

| Feature | Default | Notes |
| --- | --- | --- |
| Live Runtime Verifier (`/asc verify`) | Enabled | Runs 8 non-destructive in-memory probes (`<5ms`) against active listeners and packet transforms (`PASS`, `NATIVE`, `WARNING`, `FAIL`, `OPT-IN`). |
| Diagnostic Bundle (`/asc report`) | Enabled | Async, rate-limited HTML + JSON report export for bug reports. Excludes world seeds, `secret.key`, IPs, OS paths, player PII, and raw logs, with HTML escaping, strict CSP, and 10-bundle rotation. |
| Recon Monitor 2.0 + `/asc inspect` | Enabled | Alert-only (never auto-bans). Tracks SeedCrackerX liftable/regular structure bits, placement entropy, path straightness, circular heading entropy, temporal rate, and Eye of Ender / Explorer Map / teleport-grace discounts across `NORMAL`, `ELEVATED`, and `SUSPICIOUS` tiers. |
| Public Developer API (`ServicesManager`) | Enabled | Exposes `AntiSeedCrackerAPI`, Java 25 `sealed` `ProtectionOutcome` types, and Paper/Folia-safe `ReconAlertEvent` (cancellable) + `ProtectionVerifiedEvent`. |
| Global Sound & Thunder Shield | Enabled | Masks Wither (`1023`), Ender Dragon (`1028`), End Portal (`1038`), and distant thunder (`>128m`) origins to the receiver's position while randomizing distant thunder `seed` and `pitch` (`[0.8, 1.0]`). |
| Dimension-Group `hashedSeed` Spoofing | Enabled | Persists a 256-bit `secret.key` and derives per-dimension-group `HMAC-SHA256` fake `hashedSeed` values on `26.1`-`26.3` (reports `NATIVE` and skips automatically on `26.4+`). |
| Enchantment RNG + Netty Window Mask | Enabled | Randomizes `xpSeed` on `PrepareItemEnchantEvent` and masks `OPEN_WINDOW`/`WINDOW_PROPERTY`/`CLOSE_WINDOW` packets by exact `containerId` (MC `26.4` menu ID `14` aware). |
| Chest & Vault Loot-Order Shuffle | Enabled | Shuffles loot order on `LootGenerateEvent` (including axe-broken chests) and `BlockDispenseLootEvent` (Trial Chambers Vaults/Spawners) without changing dropped items. |
| Brigadier & Tab-Complete Hardening | Enabled | Unwraps `/execute ... run ...` and `/return run ...` chains using Brigadier grammar and strips blocked commands from `TabCompleteEvent` and `AsyncTabCompleteEvent`. |
| Worldgen & Bedrock Auditor (`/asc audit`) | Enabled | Checks `spigot.yml`, `config/paper-world-defaults.yml`, `config/paper-global.yml`, per-dimension `feature-seeds.features` (`#14587`), `level-seed` entropy, and world datapacks for bedrock `material_rule` / `noise_settings` overrides. |
| 8-Channel Explorer Map Scrubber | Enabled | Scrubs structure markers (including `26.3+` Abandoned Camp maps) across 8 packet channels with recursive Bundle/Shulker inspection and macro-cell anchored coordinates. |
| End Spikes / End Cities / Eye of Ender | Enabled | Shuffles End pillar heights while preserving iron cages, replaces End City glass, and redirects Eyes of Ender to restart-stable world-wide HMAC-SHA256 fake strongholds. |
| Slime Chunk Obfuscation | Opt-in (`false`) | Cancels underground natural slime spawns (`Y < 40`) before NMS allocation while leaving surface swamp spawns alone. |

## Test Suite

Running `mvn clean verify` executes 21 JUnit 5 unit suites plus a Java 25 `ClassFile` shaded-JAR bytecode integration test (`ShadedJarIntegrityIT`) with JaCoCo `0.8.16` coverage:
- `CryptoSecurityEmpiricalTest`: Strict Avalanche Criterion (SAC), monobit balance, byte-lane chi-squared, Bit Independence (BIC), 16,384-world collision resistance, and exhaustive 65,536-input `maskEnchantSeed` uniformity.
- `CommandUtilFuzzTest`: 3,600 seeded cases covering bypass payloads, benign Survival commands, and 16 KB malformed inputs.
- `StructureReconMonteCarloTest`: 2,000-trial simulation verifying `<= 0.5%` combined benign FPR across Elytra highways, ocean boating, and End City raiding vs `>= 98%` TPR on multi-type SeedCrackerX hoppers.
- `ConcurrencyTortureTest`: 16-thread `CyclicBarrier` contention test across core components.
- `StealthAntiOracleTest`, `ConfigDocConsistencyTest`, `AuditRegressionTest`, `SunriseEditionTest`, and `ShadedJarIntegrityIT`: anti-oracle parity, config/doc/license consistency, regression coverage, and shaded-JAR bytecode relocation verification.

## Requirements

- Server: Paper, Purpur, Folia, Leaf, or Canvas `26.1`-`26.4.1`
- Java: Java 25+
- Dependencies: None (PacketEvents `2.15.1` and bStats `3.2.1` are shaded and relocated inside the single plugin JAR)

## Commands & Permissions

- `/asc verify` (`antiseedcracker.admin.verify`) - Run live runtime checks on all 8 protection layers
- `/asc report` (`antiseedcracker.admin.report`) - Export sanitized HTML + JSON bundle to `plugins/AntiSeedCracker/reports/`
- `/asc inspect <player>` (`antiseedcracker.admin.inspect`) - View Recon Monitor 2.0 telemetry (`NORMAL` / `ELEVATED` / `SUSPICIOUS`)
- `/asc audit` (`antiseedcracker.admin.status`) - Audit `spigot.yml`, Paper `26.1`-`26.4.1`, per-dimension `feature-seeds`, `paper-global.yml`, bedrock datapacks, and `level-seed`
- `/asc generate-salts [paper|spigot]` (`antiseedcracker.admin.status`) - Print SecureRandom structure salts in Paper `26.4+` or legacy `spigot.yml` format
- `/asc status` / `/asc stats` / `/asc logs [1-50]` / `/asc info` (`antiseedcracker.admin.status`)
- `/asc reload` / `/asc toggle <feature> [true|false]` (`antiseedcracker.admin.manage`)
- Staff alerts: `antiseedcracker.alerts`

## Building from Source

```bash
mvn clean verify
```

The shaded plugin JAR is written to `target/AntiSeedCracker-6.4.0.jar` and the JaCoCo coverage report is written to `target/site/jacoco/`.

## License

GPL-3.0-only (GNU General Public License v3.0 only, no later editions). See [LICENSE](LICENSE).
