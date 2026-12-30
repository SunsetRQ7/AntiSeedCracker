# AntiSeedCracker

World-seed protection, Anti-ESP hardening, runtime verification, and config auditing for Paper, Purpur, Folia, Leaf, Canvas, Spigot, and CraftBukkit `26.1`-`26.4.1` (Java 25).

[![CI](https://github.com/SunsetRQ7/AntiSeedCracker/actions/workflows/build.yml/badge.svg?branch=main)](https://github.com/SunsetRQ7/AntiSeedCracker/actions/workflows/build.yml)
[![Modrinth](https://img.shields.io/modrinth/v/gQUW81Bf?label=Modrinth&color=00AF5C)](https://modrinth.com/project/gQUW81Bf)
[![bStats Servers](https://img.shields.io/bstats/servers/32378?color=1E88E5)](https://bstats.org/plugin/bukkit/AntiSeedCracker/32378)
[![License: GPL-3.0-only](https://img.shields.io/badge/License-GPL--3.0--only-blue.svg)](LICENSE)

Author: `SunsetRQ7_`

## Overview

Modern seed-cracking and coordinate tools (`SeedCrackerX`, `Nether_Bedrock_Cracker`, sound locators, GPU lattice solvers) do not rely on `/seed`. They recover world seeds and player positions from:
- Enchanting table RNG state (`xpSeed` and `WINDOW_PROPERTY` ID 3)
- Chest and Trial Chambers Vault loot-order RNG, including breaking unopened chests
- Login and respawn `hashedSeed` packets on MC `26.1`-`26.3` (removed by Mojang in `26.4+`)
- Global Wither, Ender Dragon, End Portal, and distant thunder sound coordinates
- Default structure salts, Paper `feature-seeds` / `slime-chunk-seed` values (including Paper `26.4` bug `#14587`), and vanilla bedrock `material_rule` patterns
- Fast or slow multi-structure recon flights and explorer maps
- Client-side Health, Potion, Equipment, and Container ESP mods

AntiSeedCracker closes these leaks while keeping vanilla Survival gameplay intact and giving attackers no clean oracle to detect it. See [ARCHITECTURE.md](docs/ARCHITECTURE.md) for the Folia/Netty thread model and [THREAT_MODEL.md](docs/THREAT_MODEL.md) for threat boundaries.

## Protections

| Feature | Default | Notes |
| --- | --- | --- |
| Live Runtime Verifier (`/asc verify`) | Enabled | Runs 9 non-destructive in-memory probes (`<10ms`) against active listeners and packet transforms (`PASS`, `NATIVE`, `WARNING`, `FAIL`, `OPT-IN`). |
| Anti-ESP v2.0 | Enabled | Masks other players' health with per-entity quantized jitter (preserving `0.0f` death), scrambles potion amplifiers and durations into stable `[220, 960]` tick ranges, strips absorption/air-ticks, clamps equipment counts, scrubs lodestone/shulker/bundle metadata and block-entity loot seeds, and preserves elytra `DAMAGE` for broken-elytra textures. |
| Recon 4.0 + `/asc inspect` | Enabled | Alert-only (never auto-bans). Combines Rényi-2 collision entropy, Miller-Madow Shannon entropy, Quantum Jensen-Shannon Divergence, Schnakenberg entropy production, TA-MSD anomalous diffusion, lag-1 VACF, circular Rayleigh stats, and Touch-and-Go interaction tracking. Catches slow/stealthy 20-minute-spaced crackers while keeping `0.00%` benign FPR in simulation. |
| Post-Quantum KDF & DP | Enabled | Uses Java 25 JEP 510 `HKDF-SHA512` + `SHA3-256` domain-separated subkeys and deterministic Discrete Laplace `(ε, 0)`-DP offsets on Eye of Ender strongholds to defeat `1/M` averaging attacks. |
| Diagnostic Bundle (`/asc report`) | Enabled | Async, rate-limited HTML + JSON export. Excludes world seeds, `secret.key`, IPs, OS paths, player PII, and raw logs, with HTML escaping, strict CSP, and 10-bundle rotation. |
| Public Developer API (`ServicesManager`) | Enabled | Exposes `AntiSeedCrackerAPI`, Java 25 `sealed` `ProtectionOutcome` types, and Folia-safe `ReconAlertEvent` + `ProtectionVerifiedEvent`. |
| Global Sound & Thunder Shield | Enabled | Masks Wither (`1023`), Ender Dragon (`1028`), End Portal (`1038`), distant raid horns, and distant thunder (`>128m`) origins while randomizing distant thunder `seed` and `pitch`. |
| Dimension-Group `hashedSeed` Spoofing | Enabled | Persists a 256-bit `secret.key` and derives per-dimension-group `HMAC-SHA256` fake `hashedSeed` values on `26.1`-`26.3` (reports `NATIVE` and skips on `26.4+`). |
| Enchantment RNG + Netty Window Mask | Enabled | Randomizes `xpSeed` on `PrepareItemEnchantEvent` and masks `OPEN_WINDOW`/`WINDOW_PROPERTY`/`CLOSE_WINDOW` packets by exact `containerId`. |
| Chest & Vault Loot-Order Shuffle | Enabled | Shuffles loot order with `SecureRandom` on `LootGenerateEvent` and `BlockDispenseLootEvent` without changing dropped items. |
| Stealth Brigadier & Tab-Complete | Enabled | Unwraps `/execute ... run ...` and `/return run ...` chains, strips blocked commands from sync/async tab-complete, and replies with vanilla `command.unknown.command` when `stealth_mode` is enabled. |
| Worldgen & Bedrock Auditor (`/asc audit`) | Enabled | Checks `spigot.yml`, `config/paper-world-defaults.yml`, `config/paper-global.yml`, per-dimension `feature-seeds`, `level-seed` entropy, Paper item-obfuscation overlaps, and bedrock datapacks. Includes `/asc generate-bedrock-datapack`. |
| 8-Channel Explorer Map Scrubber | Enabled | Scrubs structure markers (including `26.3+` Abandoned Camp maps) across 8 packet channels with recursive Bundle/Shulker inspection. |
| End Spikes / End Cities / Eye of Ender | Enabled | Shuffles End pillar heights while preserving iron cages, replaces End City glass, and redirects Eyes of Ender to restart-stable fake strongholds. |
| Slime Chunk Obfuscation | Opt-in (`false`) | Cancels underground natural slime spawns (`Y < 40`) before NMS allocation while leaving swamp spawns untouched. |

## Test Suite

Running `mvn clean verify` executes 24 JUnit 5 unit suites plus a Java 25 `ClassFile` shaded-JAR bytecode integration test (`ShadedJarIntegrityIT`) with JaCoCo coverage:
- `QuantumPhysicsAndPsychTest`: Rényi-2, Miller-Madow, QJSD, Schnakenberg `σ_step`, TA-MSD `α`, VACF, Rayleigh stats, Discrete Laplace DP, HKDF-SHA512, Anti-ESP v2.0 stealth jitter, and 500-trial slow SeedCrackerX detection.
- `CryptoSecurityEmpiricalTest`: SAC, monobit balance, byte-lane chi-squared, BIC, 16,384-world collision resistance, and exhaustive 65,536-input `maskEnchantSeed` uniformity.
- `CommandUtilFuzzTest`: 3,600 seeded cases covering bypass payloads, benign Survival commands, and 16 KB malformed inputs.
- `StructureReconMonteCarloTest`: 2,000-trial simulation verifying `<= 0.5%` combined benign FPR across Elytra highways, ocean boating, and End City raiding vs `>= 98%` TPR on multi-type SeedCrackerX hoppers.
- `ConcurrencyTortureTest`: 16-thread `CyclicBarrier` contention test across core components.
- `StealthAntiOracleTest`, `ConfigDocConsistencyTest`, `AuditRegressionTest`, `V650HardeningTest`, and `ShadedJarIntegrityIT`: anti-oracle parity, config/doc/license consistency, regression coverage, and shaded-JAR bytecode relocation checks.

## Requirements

- Server: Paper, Purpur, Folia, Leaf, Canvas, Spigot, or CraftBukkit `26.1`-`26.4.1`
- Java: Java 25+
- Dependencies: None (`PacketEvents 2.15.1` and `bStats 3.2.1` are shaded and relocated)

## Commands & Permissions

- `/asc verify` (`antiseedcracker.admin.verify`) — Run live runtime probes on all 9 protection layers
- `/asc report` (`antiseedcracker.admin.report`) — Export sanitized HTML + JSON report bundle
- `/asc inspect <player>` (`antiseedcracker.admin.inspect`) — View Recon 4.0 telemetry and threat narrative
- `/asc audit` (`antiseedcracker.admin.status`) — Audit server configs, item-obfuscation overlaps, and bedrock datapacks
- `/asc generate-salts [paper|spigot]` (`antiseedcracker.admin.status`) — Print SecureRandom structure salts
- `/asc generate-bedrock-datapack [world]` (`antiseedcracker.admin.manage`) — Generate cryptographic bedrock hardening datapack
- `/asc status` / `/asc stats` / `/asc logs [1-50]` / `/asc info` (`antiseedcracker.admin.status`)
- `/asc reload` / `/asc toggle <feature> [true|false]` (`antiseedcracker.admin.manage`)
- Staff alerts: `antiseedcracker.alerts`

## Building from Source

```bash
mvn -B clean verify
```

Output JAR: `target/AntiSeedCracker-6.6.0.jar`. Coverage report: `target/site/jacoco/`.

## License

GPL-3.0-only (GNU General Public License v3.0 only, no later editions). See [LICENSE](LICENSE).
