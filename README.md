# AntiSeedCracker

Stealth world-seed protection, live runtime verifier, public developer API, and empirical security suite for Paper, Purpur, Folia, Leaf, and Canvas `26.1`-`26.4.1` (Java 25).

[![CI](https://github.com/SunsetRQ7/AntiSeedCracker/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/SunsetRQ7/AntiSeedCracker/actions/workflows/ci.yml)
[![Modrinth](https://img.shields.io/modrinth/v/gQUW81Bf?label=Modrinth&color=00AF5C)](https://modrinth.com/project/gQUW81Bf)
[![bStats Servers](https://img.shields.io/bstats/servers/32378?color=1E88E5)](https://bstats.org/plugin/bukkit/AntiSeedCracker/32378)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

## Why AntiSeedCracker?

Modern seed-cracking and coordinate-exploit tools (`SeedCrackerX`, `Nether_Bedrock_Cracker`, `Meteor SoundLocator`, GPU lattice solvers) do not rely on `/seed`. They reconstruct world seeds and base coordinates from:
- Enchanting table RNG state (`xpSeed` and `WINDOW_PROPERTY` ID 3)
- Chest and Trial Chambers Vault loot-order RNG (including breaking unopened chests directly)
- Login/respawn `hashedSeed` packets (MC `26.1`-`26.3`; removed natively by Mojang in `26.4+`)
- Global Wither/Ender Dragon/End Portal sound coordinates and distant lightning thunder (`entity.lightning_bolt.thunder`)
- Vanilla structure salts, Paper `feature-seeds` / `slime-chunk-seed` misconfigurations (including Paper `26.4` bug `#14587`), and vanilla bedrock `material_rule` patterns
- Rapid multi-structure reconnaissance flights and Cartographer/Buried Treasure/Abandoned Camp explorer maps

AntiSeedCracker hardens these surfaces with **zero friction for normal Survival gameplay** by default. See [ARCHITECTURE.md](docs/ARCHITECTURE.md) for the Folia/Netty thread-ownership matrix and [THREAT_MODEL.md](docs/THREAT_MODEL.md) for the formal STRIDE analysis and empirical proof suite.

## Core Protections

| Feature | Default | Notes |
| --- | --- | --- |
| **Live Runtime Verifier (`/asc verify`)** | Enabled | Executes 8 non-destructive `<5ms` in-memory probes against live listeners and transforms (`PASS`, `NATIVE`, `WARNING`, `FAIL`, `OPT-IN`) — including live Brigadier bypass payloads, HMAC parity, Netty enchantment mask, sound shield, and Recon 2.0 calibration. |
| **Sanitized Diagnostic Bundle (`/asc report`)** | Enabled | Async, rate-limited, CSP-hardened HTML + JSON report generator for public GitHub issues. Allowlist-only DTO excludes world seeds, `secret.key`, server IPs, OS paths, player PII, and raw logs, with strict XSS escaping and 10-bundle rotation. |
| **Recon Intelligence 2.0 + `/asc inspect`** | Enabled | Strictly alert-only (never auto-bans). Combines dual SeedCrackerX liftable/regular bit accumulators, Shannon placement entropy, path straightness, rotation-invariant circular heading entropy, temporal rate, and targeted Eye of Ender / Explorer Map / teleport-grace discounts into explainable `NORMAL`, `ELEVATED`, and `SUSPICIOUS` tiers. |
| **Public Developer API (`ServicesManager`)** | Enabled | Exposes `AntiSeedCrackerAPI`, Java 25 `sealed` `ProtectionOutcome` types, and Paper/Folia-safe `ReconAlertEvent` (cancellable) + `ProtectionVerifiedEvent` for Discord webhooks and moderation bridges. |
| **Global Sound & Thunder Coordinate Shield** | Enabled | Masks Wither (`1023`), Ender Dragon (`1028`), End Portal (`1038`), and distant thunder (`>128m`) origins to the receiver's cached position while randomizing distant thunder `seed` and `pitch` (`[0.8, 1.0]`) to defeat cross-account strike fingerprinting. |
| **Dimension-Group Stealth `hashedSeed` Spoofing** | Enabled | Persists a 256-bit `secret.key` and derives per-dimension-group `HMAC-SHA256` fake `hashedSeed`s (`26.1`-`26.3`; reports `NATIVE` and auto-skips on `26.4+`). |
| **Netty-Native Enchantment RNG + Window Mask** | Enabled | Same-tick `PrepareItemEnchantEvent` randomization + Netty-native `OPEN_WINDOW`/`WINDOW_PROPERTY`/`CLOSE_WINDOW` state machine (`containerId`-exact, MC `26.4` menu ID `14` aware). |
| **Chest & Vault Loot-Order RNG Shuffle** | Enabled | Shuffles loot order on `LootGenerateEvent` (including axe-broken chests) and `BlockDispenseLootEvent` (Trial Chambers Vaults/Spawners) without altering item drops. |
| **Brigadier & AsyncTabComplete Hardening** | Enabled | Brigadier-grammar-aware `/execute ... run ...` and `/return run ...` unwrapper plus `TabCompleteEvent` / `AsyncTabCompleteEvent` stealth stripping. |
| **Worldgen, ESP & Bedrock Auditor (`/asc audit`)** | Enabled | Audits `spigot.yml`, `config/paper-world-defaults.yml`, `config/paper-global.yml`, per-dimension `feature-seeds.features` (`#14587`), `level-seed` entropy, and world datapacks for `worldgen/material_rule` / `noise_settings` bedrock overrides. |
| **8-Channel Explorer Map Scrubber** | Opt-in (`false`) | Scrubs structure markers (including `26.3+` Abandoned Camp maps) across 8 packet channels with recursive Bundle/Shulker scrubbing. |
| **End Spikes / End Cities / Eye of Ender / Slime** | Opt-in (`false`) | Optional hardcore world-altering layers for servers that want maximum deterrence. |

## Empirical Security Verification

Running `mvn clean verify` executes **16 JUnit 5 test suites** (including JaCoCo `0.8.16` Java 25 bytecode coverage) in under 3 seconds:
- **Cryptographic Proof (`CryptoSecurityEmpiricalTest`)**: Strict Avalanche Criterion (SAC), monobit uniformity, byte-lane $\chi^2$, Bit Independence (BIC), 16,384-world collision resistance, and exhaustive 65,536-input `maskEnchantSeed` uniformity.
- **Brigadier Fuzzer (`CommandUtilFuzzTest`)**: 3,600 deterministic seeded cases (1,600 bypass payloads, 1,600 benign Survival commands, 400 chaos/ReDoS payloads up to 16 KB).
- **Recon 2.0 Monte Carlo (`StructureReconMonteCarloTest`)**: 2,000-trial simulation proving `<= 0.5%` combined benign FPR across Elytra highways, ocean boating, and End City raiding vs `>= 98%` TPR on multi-type SeedCrackerX hoppers.
- **16-Thread Concurrency Torture (`ConcurrencyTortureTest`)**: `ExecutorService` + `CyclicBarrier` multi-wave contention test across all 5 core components.

## Requirements

- **Server**: Paper, Purpur, Folia, Leaf, or Canvas `26.1`-`26.4.1`
- **Java**: Java 25+
- **Dependencies**: None (PacketEvents `2.15.1` and bStats `3.2.1` are shaded and relocated)

## Commands & Permissions

- `/asc verify` (`antiseedcracker.admin.verify`) - Run live `<5ms` non-destructive runtime self-tests on all 8 protection layers
- `/asc report` (`antiseedcracker.admin.report`) - Export privacy-sanitized, XSS-proof HTML + JSON bundle to `plugins/AntiSeedCracker/reports/`
- `/asc inspect <player>` (`antiseedcracker.admin.inspect`) - View explainable Recon Intelligence 2.0 metrics (`NORMAL` / `ELEVATED` / `SUSPICIOUS`)
- `/asc audit` (`antiseedcracker.admin.status`) - Audit `spigot.yml`, Paper `26.1`-`26.4.1`, per-dimension `feature-seeds`, `paper-global.yml`, bedrock datapacks, and `level-seed`
- `/asc generate-salts [paper|spigot]` (`antiseedcracker.admin.status`) - Print SecureRandom structure salts in Paper `26.4+` or legacy `spigot.yml` format
- `/asc status` / `/asc stats` / `/asc logs [1-50]` / `/asc info` (`antiseedcracker.admin.status`)
- `/asc reload` / `/asc toggle <feature> [true|false]` (`antiseedcracker.admin.manage`)
- Staff alerts: `antiseedcracker.alerts`

## Building from Source

```bash
mvn clean verify
```

The shaded plugin JAR is written to `target/AntiSeedCracker-6.2.1.jar` and the JaCoCo HTML/CSV coverage report is written to `target/site/jacoco/`.

## License

MIT. See [LICENSE](LICENSE).
