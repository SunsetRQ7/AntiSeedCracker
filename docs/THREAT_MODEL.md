# AntiSeedCracker Threat Model (`v6.7.0`)

This document defines the adversary capabilities, STRIDE threat surface, honest mitigation boundaries, and automated empirical proofs for AntiSeedCracker on Minecraft `26.1`–`26.4.1`.

## Adversary Profile

- **Passive Client Modder**: Runs `SeedCrackerX`, `Meteor SoundLocator`, `RusherHack`, or `Wurst Coord Logger` on an otherwise normal Survival account.
- **Active Multi-Account / Automated Recon**: Uses Elytra/boat routes or alt accounts to collect structure coordinates, enchanting table `xpSeed` samples, unopened chest loot orders, and thunder strike timings for GPU lattice solvers (`Nether_Bedrock_Cracker`, `Bedrock Seedcracker`).
- **Command-Parser Bypass Attacker**: Attempts to extract `/seed` or `/locate` via nested Brigadier `/execute ... run ...`, `/return run ...`, collapsed relative/local coordinates (`~~~`, `^^^`), scoreboard/NBT `run` tokens, or tab-completion probing.

## STRIDE & 2026 Attack Vector Matrix

| Attack Vector | STRIDE Category | Mitigation Layer | Default | Honest Boundary / Residual Risk |
| --- | --- | --- | --- | --- |
| `hashedSeed` packet leak (`JoinGame` / `Respawn`) | Information Disclosure | `LoginPacketInterceptor`, `RespawnPacketInterceptor`, `SeedManager` (HMAC-SHA256 per dimension group) | Enabled (`26.1`–`26.3`); **Native** (`26.4+`) | Mojang removed `hashedSeed` natively in MC `26.4+`; plugin detects and skips automatically. |
| Enchanting Table SGA `xpSeed` leak | Information Disclosure | `EnchantmentRngProtector` (same-tick refresh) + `EnchantmentPacketInterceptor` (Netty property-3 mask) | Enabled | Masks upper 12 bits with `0xFFF0` while keeping vanilla lower-4-bit `0` invariant; handles MC `26.4` menu ID `14` shift. |
| Chest / Trial Vault loot-order RNG | Information Disclosure | `LootTableRngProtector` (`LootGenerateEvent` + `BlockDispenseLootEvent` Fisher-Yates shuffle) | Enabled | Preserves exact item drops; shuffles slot ordering to break LCG state recovery. |
| Wither (`1023`), Dragon (`1028`), End Portal (`1038`) & Distant Thunder coord triangulation | Information Disclosure | `GlobalSoundCoordInterceptor` (rewrites origin to receiver's cached pos; randomizes distant thunder `seed` and `pitch` in `[0.8, 1.0]`) | Enabled | Local thunder (`<= 128m`) remains unspoofed for natural Survival audio. |
| Brigadier `/execute` & `/return run` command bypasses | Elevation of Privilege / Bypass | `CommandUtil` Brigadier subcommand consumer + `CommandProtectionListener` + `AsyncTabCompleteEvent` stripping | Enabled | Chains deeper than `MAX_EXECUTE_DEPTH` (`16`) fail-closed via `DEPTH_EXCEEDED_SENTINEL`. |
| Rapid multi-structure SeedCrackerX reconnaissance | Information Disclosure | `StructureReconMonitor` (Recon Intelligence 2.0: dual liftable/regular bits, Shannon entropy, path straightness, circular heading entropy) | Enabled (Alert-Only) | Strictly alert-only; never auto-bans. A slow, patient attacker mimicking normal exploration over days cannot be distinguished mathematically without harming legitimate players. |
| Vanilla structure salts, Paper `#14587`, default `slime-chunk-seed`, `level-seed` entropy | Configuration Tampering / Disclosure | `WorldConfigAuditor` (`/asc audit`, `/asc generate-salts`) | Enabled | Plugin cannot rewrite `paper-world-defaults.yml` safely at runtime; flags exact gaps and Paper `#14587` (`0` generated `feature-seeds.features`) with `FAIL` in `/asc verify`. |
| **Bedrock Floor/Roof Pattern Cracking** (`Nether_Bedrock_Cracker`) | Information Disclosure | `WorldConfigAuditor` scans `<world>/datapacks/` for `worldgen/material_rule` / `noise_settings` overrides | Audit Enabled | **Honest Boundary**: Bedrock placement is baked during chunk generation and cannot be fixed retroactively by a packet plugin without causing visible seams. On **MC `26.3`–`26.4.1`** (`pack.mcmeta` `min_format: [121, 0]`, `max_format: [129, 0]`), Mojang modularized bedrock into standalone `data/minecraft/worldgen/material_rule/bedrock_floor.json` and `bedrock_roof.json` files (e.g., managed dynamically by [SeedVeil](https://hangar.papermc.io/mrpunky/SeedVeil) on new worlds). |
| Explorer Map structure coords (incl. `26.3+` Abandoned Camp) | Information Disclosure | `MapSeedInterceptor` (8-channel scrubber with recursive Bundle/Shulker inspection and macro-cell coordinate anchoring) | Enabled | Toggleable via `treasure_map_protection.enabled` or `/asc toggle treasuremap`. |
| Diagnostic report secret/PII leakage or HTML XSS | Information Disclosure / Tampering | `DiagnosticReportGenerator` (allowlist-only DTO, zero-JS strict CSP, HTML escaping, BiDi stripping, symlink rejection, atomic write, 10-bundle cap) | Enabled | Never reads or emits world seeds, `secret.key`, IPs, OS paths, player PII, or raw logs. |

## Empirical Proof Matrix (`./gradlew clean check assemble`)

Every critical security claim is backed by deterministic, automated JUnit 5 verification in `src/test/java/me/sunsetrqsv/antiseedcracker/security/` and runs on every commit via GitHub Actions (`.github/workflows/build.yml`):

| Test Suite | Empirical Proof Executed | Pass Threshold |
| --- | --- | --- |
| `CryptoSecurityEmpiricalTest` | Strict Avalanche Criterion (SAC: 8,192 bit-flip pairs), Monobit uniformity (16,384 worlds), Byte-lane Chi-Square ($\chi^2$, $df=255$), Bit Independence (BIC), 16,384-world collision resistance, cross-server key isolation, and exhaustive 65,536-input `maskEnchantSeed` uniformity | Global SAC $\in [0.494, 0.506]$, all 64 bits $\in [0.475, 0.525]$, $\chi^2 \le 335.0$, `0` collisions, `0` low-nibble leaks |
| `CommandUtilFuzzTest` | 3,600 deterministic seeded cases: 1,600 obfuscated `/execute` + `/return run` + collapsed-coord bypasses, 1,600 benign Survival/decoy commands, 400 chaos/ReDoS payloads up to 16 KB | `0 / 1,600` false negatives, `0 / 1,600` false positives, `0` crashes / `StackOverflowError` |
| `StructureReconMonteCarloTest` | 2,000-trial seeded Monte Carlo simulation: 500 Elytra Highway + 500 Ocean Boating + 500 End City Raiding vs 500 SeedCrackerX Multi-Type Zigzag Hoppers | Per-profile benign FPR $\le 1.0\%$, combined benign FPR $\le 0.5\%$, attack TPR $\ge 98.0\%$ |
| `ConcurrencyTortureTest` | 16-thread `ExecutorService` + `CyclicBarrier` (4 synchronized contention waves) hammering `SeedManager`, `StructureReconMonitor`, `GlobalSoundCoordInterceptor`, `EnchantmentPacketInterceptor`, and `DiagnosticReportGenerator` simultaneously | `0` uncaught `Throwable`s, `100%` bitwise match against single-thread golden values, `0` post-disconnect leaks |
| `ApiContractTest` | Exhaustive Java 25 `sealed` `ProtectionOutcome` mapping + JEP 513 pre-`super` validation & cancellability on `ReconAlertEvent` / `ProtectionVerifiedEvent` | `100%` contract compliance |
