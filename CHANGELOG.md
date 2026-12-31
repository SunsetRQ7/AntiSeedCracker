# Changelog

## [6.7.0] - 2026-12-31

### Added
- **Multi-Module Gradle Build & Universal JARs (`1.21.0`–`26.4.1`)**: Switched the build to Gradle 9.9.4 targeting Java 21 bytecode (`--release 21`), shipping two universal JARs: `AntiSeedCracker-6.7.0-Bukkit.jar` (Paper, Purpur, Folia, Leaf, Canvas, Spigot, CraftBukkit) and `AntiSeedCracker-6.7.0-Sponge.jar` (SpongeAPI `12`–`22` with PacketEvents).
- **Shared Design System (`AscTheme`)**: Unified color tokens, status badges, and interactive chat pills across Bukkit, Sponge, and HTML diagnostic reports. Added a distinct color for `UNVERIFIED` checks in HTML reports.
- **Sponge Feature & Command Parity**: Added `/asc help`, clickable `/asc status`, `/asc verify`, optional-state `/asc toggle <feature>` (flips state when omitted) with `[Undo]`, dynamic plugin version reporting, and async execution for `/asc audit` and `/asc generate-bedrock-datapack`.

### Changed
- **Compact Admin Chat UI**: Reworked `/asc status` into a compact overview with clickable drill-down groups (`core`, `esp`, `worldgen`, `monitors`) and `[ON]`/`[OFF]` pills so output fits inside the default 10-line Minecraft chat window. Paginated `/asc help` and `/asc logs`, made `/asc verify` failure-first with a collapsed summary of passing checks, and added direct action buttons to `/asc audit` and `/asc toggle`.
- **Plain-Language Diagnostics**: Replaced internal implementation jargon in `/asc verify`, `/asc inspect`, and `/asc generate-salts` with plain-English explanations and hover tooltips.
- **Survival-Safe Defaults**: World-altering protections (`eye_of_ender_protection`, `treasure_map_protection`, `end_spikes`, `end_cities`, `slime_chunk_obfuscation`) default to `false` (opt-in) so fresh installs never surprise survival players.

### Fixed
- **MC `26.4.1` Shelf Display Item Leak (Paper `#14614`)**: Extended `AntiEspInterceptor.scrubBlockEntityNbt` to recursively scrub nested item/container compounds (`Items`, `items`, `item`, `Item`, `components`, `tag`, bounded depth 6) so shelf display items do not leak enchantment or container NBT.
- **Anti-ESP Entity Ownership & Recon False Positives**: Fixed atomic entity-ID ownership tracking and `selfId <= 0` guards in `AntiEspInterceptor`, gated `StructureReconMonitor` interactions within 64 blocks / 5 minutes with counter reset, cleaned up `CommandProtectionListener` on disable, and fixed legacy `&` formatting with `<arg>` tokens in `ChatTheme.parseUserText`.

## [6.6.0] - 2026-12-30

### Added
- **Universal Spigot & CraftBukkit Support (Single JAR)**: AntiSeedCracker now runs on **Paper, Purpur, Folia, Leaf, Canvas, Spigot, and CraftBukkit** from a single shaded JAR.
- **Relocated Adventure `4.26.1` + Universal `ChatTheme.send`**: Shaded and relocated Adventure (`me.sunsetrqsv.antiseedcracker.lib.adventure`) with 3-tier delivery — native Adventure 4/5 on Paper/Folia/Purpur/Leaf/Canvas, Bungee JSON (full hex, hover, click, vanilla translatables) on Spigot players, and legacy section formatting on CraftBukkit and consoles.
- **Isolated `PaperCompatBridge` & Event Bridges**: Isolated all Paper-only event listeners (`AsyncTabCompleteEvent`, `PreCreatureSpawnEvent`, `PlayerPostRespawnEvent`), `RegistryAccess`/`TagKey`, `DataComponentTypes`, `EnderSignal#setTargetLocation(loc, false)`, and Folia region-ownership checks behind runtime-guarded bridge classes with Bukkit/Spigot fallbacks (`CreatureSpawnEvent`, `PlayerRespawnEvent`, `Registry.STRUCTURE`/`BIOME`, `MapMeta`).
- **Bytecode Spigot-Isolation Proof (`ShadedJarIntegrityIT`)**: Extended the Java 25 `ClassFile` integration test to prove that zero core plugin classes outside the guarded bridges reference `io/papermc/` or `com/destroystokyo/` types and zero unshaded Adventure/PacketEvents/bStats classes leak.
- **Penetration & Compatibility Suite (`SpigotBukkitAndPenTest`)**: Added red-team tests for Brigadier smuggling, Anti-ESP poisoned floats & loot-seed NBT variants, sound fixed-point overflow clamping, non-finite map coordinates, and pure Bukkit `CommandSender` chat delivery.

## [6.5.1] - 2026-12-30

### Bug Fixes
- Cancelled outbound `UPDATE_ATTRIBUTES` packets in `AntiEspInterceptor` when all properties in the packet are stripped, avoiding empty attribute packets on the wire.
- Guarded `QuantumKinematics.schnakenbergEntropyProductionPerStep` and `quantumJsDivergence` against jagged or null transition-matrix rows, guarded `jacobiEigenvalues` for `n <= 1`, and guarded `rayleighPValue` and `sampleDeterministicDiscreteLaplace` against non-finite inputs while eliminating `log(1 - p)` cancellation for large scales and `ByteBuffer` allocations on hot paths.
- Fixed a potential `StringIndexOutOfBoundsException` in `AdminCommand.helpLine` when formatting non-direct commands without `<` or `[` placeholders, and updated `/asc help` to reference `Recon 4.0`.
- Switched `SeedManager.derivePostQuantumSubkey` domain prefix to a version-agnostic `"antiseedcracker:pq:"` namespace so derived DP offsets stay stable across future releases.
- Extended `ProtectionVerifier.probeAntiEspShield` to verify per-entity health jitter and `[220, 960]` potion duration masking live, and removed stale `Recon 2.0` labels.

## [6.5.0] - 2026-12-30

### Security & Stealth (Anti-Oracle)
- Removed the constant `200`-tick potion duration fingerprint in `AntiEspInterceptor`: `ENTITY_EFFECT` durations now map deterministically per `(entityId, effectId)` into a plausible `[220, 960]` tick range (while keeping `amplifier` masked to `0`).
- Added per-entity deterministic half-heart jitter to quantized health masking (`maskOtherPlayerHealth(health, true, entityId)`) so opponents do not share a uniform `{20, 14, 8}` fingerprint while always preserving `0.0f` death state.
- Fixed `AntiEspInterceptor` rate-limit cache eviction to remove expired entries before clearing, preventing log-flood resets during active probing.

### Fixed & Updated
- Added missing Anti-ESP v2.0 toggle keys to `/asc toggle`: `antiespeffects`, `antiespmeta`, `antiespcount`, and `antiespelytra`.
- Updated `plugin.yml` command usage to include `generate-bedrock-datapack` and aligned the `antiseedcracker.admin.inspect` description with Recon 4.0.
- Removed stale `v3.x` parity notes from `config.yml`, updated `SECURITY.md`, `CONTRIBUTING.md`, `docs/`, and GitHub issue templates for `6.5.0` and Java 25.
- Added regression tests covering per-entity health jitter and potion duration masking in `QuantumPhysicsAndPsychTest`.

## [6.4.5] - 2026-12-30

### Added
- **Quantum-Inspired Information Theory & Statistical Physics Engine (`QuantumKinematics`)**: Pure Java 25, NaN-safe, zero-dependency implementation of normalized Rényi-2 collision entropy (`η₂`), Miller-Madow bias-corrected Shannon entropy, Quantum Jensen-Shannon Divergence (`QJSD`) via cyclic Jacobi eigendecomposition on transition-graph Laplacian density matrices (`ρ = L / Tr(L)`), time-invariant Schnakenberg non-equilibrium entropy production (`σ_step`), short-lag TA-MSD anomalous diffusion (`α`), lag-1 cosine velocity autocorrelation (`c₁`), circular Rayleigh statistics, and deterministic Two-Sided Geometric `(ε, 0)`-Differential Privacy (`Discrete Laplace`).
- **Post-Quantum Cryptographic Hardening (`SeedManager`)**: Java 25 JEP 510 `HKDF-SHA512` + `SHA3-256` domain-separated subkey derivation (`>=128`-bit Grover-resistant post-quantum margin) and anti-averaging deterministic DP offsets for `EyeOfEnderProtector` (with smooth `64`-block portal-room tapering).
- **Dedicated Netty Anti-ESP v2.0 (`AntiEspInterceptor`)**:
  - `ENTITY_EFFECT` potion amplifier (`26.x` `i16`) and exact duration masking for other players while preserving visible combat particles.
  - Zero-Oracle **Quantized Health Spoofing** (`20.0f / 14.0f / 8.0f` buckets, preserving `0.0f` death state) eliminating the constant-`20.0f` PvP oracle tell.
  - Other-player **absorption hearts** & **underwater air-ticks** scrubbing (`ENTITY_METADATA`), non-self equipment stack-count clamping (`sanitize_equipment_count`), and Paper 26.x **elytra broken-texture `damage` preservation**.
- **Adversarial Psychology & Admin UX Overhaul**:
  - **Recon 4.0 Touch-and-Go Detector**: tracks chest/block interactions vs. crackable structure visits and catches slow/stealthy seed-crackers (20+ min spacing) via time-invariant `η₂` + `σ_step` while maintaining **0.00% FPR** across Highway, Ocean, and End City trials.
  - **Alert-Fatigue Prevention**: L0 Risk Verdict banner in `/asc status`, plain-English Threat Narrative + Confidence Band + Recommended Next Action in `/asc inspect`, Action-Required priority grouping + Paper item-obfuscation overlap detection in `/asc audit`, and Executive Posture Strip in `/asc report` HTML dashboards.
  - **Config Migration v8** and cross-version **Adventure 4 & 5** binary compatibility (`Paper 26.1.2` through `26.4.1`, `Purpur`, `Folia`, `Canvas`, `Leaf`).

## [6.4.0] - 2026-12-29

### Security & Anti-Oracle Hardening
- Fixed `WorldConfigAuditor` Paper `26.4+` manual `structure-seeds.structure-sets` validation to verify that each configured salt actually differs from its vanilla default (including `minecraft:abandoned_camp: 91231127`) instead of counting key count alone, and capped the audit grade at `A` when `paper-global.yml` has sanitizer bypasses or unobfuscated `minecraft:lodestone_tracker`.
- Fixed `StructureReconMonitor` structure resolution on MC `26.3+` to support `#tag` entries and prefix-expand biome-split families such as `abandoned_camp` into all 18 `minecraft:abandoned_camp_*` entries with zero startup warnings, collapsing all variants into one canonical `abandoned_camp` category.
- Preserved vanilla pitch on distant `minecraft:event.raid.horn` packets in `GlobalSoundCoordInterceptor` (while continuing to mask position and `seed`), eliminating a potential audio-tell fingerprint.
- Added `#tag` validation for `/locate poi` against `RegistryKey.POINT_OF_INTEREST_TYPE` in `PlayerSessionListener`.
- Expanded `MapSeedInterceptor` structure-decoration matching (`IGLOO`, `SHIPWRECK`, `TRAIL_RUINS`, `BURIED_TREASURE`) with a bounded lookup cache and added an opt-in `treasure_map_protection.scrub_map_pixels` setting (`/asc toggle mappixels`) to wipe terrain pixels on matched explorer maps.

### Runtime Resilience & Lifecycle
- Pre-validated `config.yml` syntax before applying `/asc reload` or `/asc toggle`: malformed YAML is refused with a clear warning while keeping the active configuration and listeners running.
- Rate-limited `UpdateChecker` across reloads (10-minute cooldown per project ID) so rapid reloads no longer spawn duplicate async HTTP checks.
- Guarded `DatabaseManager.getStats()`, `getRecentEvents()`, and `pruneOldEvents()` against a missing `logs/` directory so deleting `plugins/AntiSeedCracker/logs/` at runtime never produces warning spam.
- Added native platform detection for `Canvas (Folia)` and `Leaf` in `PlatformUtil`, and stripped duplicate `[AntiSeedCracker]` logger prefixes across 11 classes.

### JVM & Netty Performance
- Eliminated per-packet allocations across hot paths: packed `long` player coordinates and allocation-free sound-key matching in `GlobalSoundCoordInterceptor`, `ThreadLocal<Mac>` + bit-shift `long` decoding in `SeedManager`, `LogEntry` record queue + reusable writer `StringBuilder` in `DatabaseManager`, disabled-feature fast return on `OPEN_WINDOW` in `EnchantmentPacketInterceptor`, deferred inventory checks in `StructureReconMonitor`, single-pass `CommandUtil.normalizeRoot`, and expired-only cooldown eviction in `DiagnosticReportGenerator` and `AdminCommand`.

### Verification & Build
- Added `ShadedJarIntegrityIT` (`maven-failsafe-plugin` + Java 25 `java.lang.classfile.ClassFile` API) to verify every relocated class reference inside the final shaded JAR during `mvn verify`, plus `SunriseEditionTest` covering all 6.4.0 fixes.

## [6.3.1] - 2026-12-29

### Bug Fixes
- Fixed a fatal startup `NoClassDefFoundError` (`BinaryTagHolder`) in `pom.xml` shading where relocating `net.kyori.adventure.nbt` rewrote PacketEvents references to Paper's `net.kyori.adventure.nbt.api.BinaryTagHolder` (which lives in `adventure-api`, not `adventure-nbt`). Excluded `net.kyori.adventure.nbt.api.**` from relocation and removed unused relocations for `provided` Adventure packages (`net.kyori.option`, `net.kyori.adventure.text.serializer`).
- Guarded `UpdateChecker` against logging after plugin disable and removed the duplicate `[AntiSeedCracker]` logger prefix.

## [6.3.0] - 2026-12-29

### Security & Stealth
- Replaced per-session `(0,0)`-clustered random strongholds and `mod 16`-quantized `/locate` caches in `SeedManager` and `EyeOfEnderProtector` with a stateless HMAC-SHA256 macro-cell lattice. Coordinates stay uniform across `x mod 16` / `z mod 16`, persist across relogs and restarts, fold inward near the world border, and stay within thin custom world height bounds.
- Tightened `/locate` parsing and validation in `PlayerSessionListener`: bare commands (`/locate`, `/locate structure`), uppercase resource locations, and unregistered structures/biomes/POIs/tags now fall through to vanilla error handling. Spoofed replies use vanilla `Component.translatable("commands.locate.<kind>.success")` with clickable `[x, ~, z]` teleport suggestions and distinct per-target keys.
- Anchored `MapSeedInterceptor.fakeWorldCoord` to the original marker's 4096-block macro-cell with identity avoidance, non-finite/null guards, and preserved prior listeners' `markForReEncode` state in exception handlers.
- Fixed Brigadier parser bypasses in `CommandUtil` for mid-token quotes and unclosed brackets in score holder names (such as `a'b` or `a[b`), and unified multi-colon/whitespace root normalization across `CommandProtectionListener` tab completion.

### Reliability, Concurrency & Folia
- Fixed `EndSpikeProtector` triggering a pillar re-shuffle on a single End crystal placement (now waits for an active dragon respawn phase with a 10-second grace window), added `isChunkLoaded` guards around cross-chunk edits, connected rebuilt iron-bar cages with block physics, and measured pillar radius along all four cardinal directions.
- Hardened lifecycle concurrency in `AntiSeedCrackerPlugin`, `SeedIntegrityTask`, and `FoliaSchedulerUtil`: made listener references `volatile`, synchronized `onDisable()` with `reloadLock`, tracked pending closing databases so shutdown never cancels an active drain, added Spigot scheduler cancellation fallback, and clamped async repeating delays to `>= 1ms`.
- Switched `DatabaseManager` shutdown to a timed poll loop so `close()` never calls `Thread#interrupt()` on in-flight NIO writes, protected today's active log file during `pruneOldEvents`, moved UTC date formatting off Netty threads onto the writer thread, and recreated missing `logs/` directories on write.
- Fixed `ConfigMigrator` so malformed YAML in `config.yml` logs a warning and aborts instead of overwriting user config with factory defaults.
- Hardened `AdminCommand`, `DiagnosticReportGenerator`, and `ProtectionVerifier`: synced `TOGGLE_SPECS` defaults with `config.yml`, moved report DB stats scanning off region threads, guaranteed `/asc report` slot release on pre-async errors, cleaned up orphan `.json` files on `.html` write failure, merged colliding sanitized stat keys, stripped BiDi marks, upgraded `probeEnchantmentRng` to a 3-sample check, and evicted the sentinel probe UUID in `probeHashedSeed`.
- Guarded `StructureReconMonitor` against `NaN`/infinity poisoning, timestamp/coordinate subtraction overflow, disabled-monitor teleport events, and concurrent snapshot races; added a re-entrancy guard to `AntiSeedCrackerService.verifyProtections()` and a null-server guard to `AntiSeedCrackerAPI.getService()`.
- Added pre-release SemVer comparison, URL path encoding, and non-array JSON safety to `UpdateChecker`, plus Windows backslash normalization for zipped datapacks in `WorldConfigAuditor`.

### Build, Docs & License
- Switched the repository license from MIT to `GPL-3.0-only` (GNU General Public License v3.0 only, no later editions) to match Modrinth and shaded `packetevents-spigot:2.15.1`, added `<licenses>` and `<developers>` metadata to `pom.xml`, and packaged `META-INF/LICENSE` inside the JAR.
- Relocated `net.kyori.adventure.nbt` inside the shaded JAR, excluded compile-only `org.jspecify:jspecify`, and added `ManifestResourceTransformer` for clean JAR manifest metadata.
- Fixed broken `.github/workflows/ci.yml` links to `build.yml`, updated `SECURITY.md` and `CONTRIBUTING.md`, and added `StealthAntiOracleTest`, `ConfigDocConsistencyTest`, and `AuditRegressionTest`.

## [6.2.1] - 2026-12-27

### Runtime Polish & Server-Admin UX
- **v3.x default config parity**: Restored `end_spikes`, `end_cities`, `eye_of_ender_protection`, and `treasure_map_protection` defaults to `enabled: true` in `config.yml` and `PluginConfig` (matching v3.x expectations while keeping every v6.x protection active and clearly toggleable).
- **Calm startup console output**: Consolidated `AntiSeedCrackerPlugin.runStartupAuditAsync()` from up to 5 separate `WARNING` lines into a single clean `INFO` summary line (`Config audit grade: X — run '/asc audit' for details.`), reserving `WARNING` strictly for an active Paper 26.4 `#14587` dual-randomizer bug.
- **Immutable tab-completion list guard**: Wrapped `AsyncTabCompleteEvent.completions()` and `TabCompleteEvent.getCompletions()` filtering in `CommandProtectionListener` with `UnsupportedOperationException` fallback to a mutable `ArrayList` copy, preventing third-party command plugins from throwing on tab-complete.
- **Anti-spam packet warning rate-limiting**: Added `AtomicBoolean` once-only warning guards to `LoginPacketInterceptor` and `RespawnPacketInterceptor` so unexpected protocol/proxy edge cases log at `WARNING` once and `FINE` thereafter.

## [6.2.0] - 2026-12-27

### Deep Adversarial Audit, Protocol & Gameplay-Preservation Hardening
- **End Pillar Iron-Bar Cage Preservation (`EndSpikeProtector`)**: Preserves vanilla 3x3x3 `IRON_BARS` cages on guarded End pillars when shuffling heights, clears old cages cleanly before shaft edits, and teleports perched `EnderCrystal` entities *after* placing the new bedrock cap.
- **Vanilla Eye of Ender Physics Preservation (`EyeOfEnderProtector`)**: Switched to Paper's 2-argument `EnderSignal.setTargetLocation(loc, false)` (`update = false`) so redirecting eyes never alters vanilla shatter probability or flight lifetime.
- **Zero-Loss Async Audit Log Shutdown (`DatabaseManager`)**: Replaced interrupt-first shutdown with a poison-pill wakeup and cleared-interrupt drain so `FileChannel` NIO writes never fail with `ClosedByInterruptException` during server stop.
- **Zero-Allocation Slime Spawn Blocking (`SlimeChunkObfuscator`)**: Switched from `CreatureSpawnEvent` to Paper's `PreCreatureSpawnEvent`, cancelling underground natural slime spawns (when opt-in enabled) before NMS entity allocation.
- **Multi-Word Tab-Complete & Multi-Colon Normalization (`CommandProtectionListener`, `CommandUtil`)**: Blocked multi-word `extra_blocked_commands` (e.g. `mv info`) from leaking in both sync and async tab-complete suggestions, precompiled `MULTI_SPACE`, and hardened multi-colon namespace stripping via `lastIndexOf(':')`.
- **Distant Raid Horn Protection & Fixed-Point Overflow Clamp (`GlobalSoundCoordInterceptor`, `PlayerSessionListener`)**: Masked distant `event.raid.horn` packets beyond `thunder_max_unspoofed_distance` (keeping local village raids 100% directional), clamped cached coordinates to `[-30_000_000, 30_000_000]` against PacketEvents `x*8` `int32` overflow, and synced cached coordinates on `PlayerChangedWorldEvent`.
- **Zero-GC Recon Counters & Folia Region Guard (`StructureReconMonitor`)**: Eliminated 3 per-visit `AtomicInteger` allocations and added a `Bukkit.isOwnedByCurrentRegion(to)` guard before `Chunk.getStructures()`.
- **Expanded Verification Suite**: Added `DatabaseManagerTest` (17 JUnit 5 suites total, 52 Java files) and new regression tests in `GlobalSoundCoordInterceptorTest`.

## [6.1.0] - 2026-12-27

### Red-Team Adversarial Audit & Protocol Bug Fixes
- **Eliminated PacketEvents `2.15.1` Unconditional Re-Encode Trap (`GlobalSoundCoordInterceptor`, `EnchantmentPacketInterceptor`, `MapSeedInterceptor`, `LoginPacketInterceptor`, `RespawnPacketInterceptor`)**:
  - PacketEvents `2.15.1` (`PacketWrapper.readEvent`) unconditionally sets `event.setLastUsedWrapper(this)`, causing full `ByteBuf` re-encoding on the Netty thread even when `reEncodeByDefault(false)` is configured and the packet was only inspected read-only.
  - Explicitly clears `event.setLastUsedWrapper(null)` on every untouched early-return and exception path across all 5 packet interceptors, eliminating Netty CPU/GC churn on every non-thunder sound, non-global effect, non-enchanting window, and non-map item packet while preventing re-encode disconnects on unknown `26.4+` entity metadata.
- **Closed Deep-Nesting `/locate` Fail-Open Bypass (`PlayerSessionListener`)**:
  - `resolveLocateCommand` now fails closed when `CommandUtil.resolveExecuteTarget` returns `DEPTH_EXCEEDED_SENTINEL` (`>16` nested `/execute` / `/return run` layers), closing an asymmetric bypass where `/seed` failed closed while `/locate` fell through.
- **Closed Sync `TabCompleteEvent` Buffer Leak (`CommandProtectionListener`)**:
  - `onTabComplete` now inspects `event.getBuffer()` for blocked seed/wrapper/admin command prefixes identically to `onAsyncTabComplete`.
- **Fixed Paper `26.4+` Omitted `slime-chunk-seed` False Negative (`WorldConfigAuditor`)**:
  - On Paper `26.4+` servers (where `spigot.yml` is removed), omitting `entities.spawning.slime-chunk-seed` leaves vanilla `987234911` active; `WorldConfigAuditor` now flags `exposedPaperSlimeSeed = true` unless `slime-chunk-seed` is customized or `all-chunks-are-slime-chunks` is `true`.
- **Fixed Post-Respawn Stale Sound Coordinate Cache (`PlayerSessionListener`)**:
  - Hooked `PlayerPostRespawnEvent` to sync `GlobalSoundCoordInterceptor` immediately upon respawn so distant thunder and Wither/Dragon/Portal masks never fall back to pre-death coordinates.
- **Hardened Custom-Radius Wither/Dragon/Portal Effect Masking (`GlobalSoundCoordInterceptor`)**:
  - Masks `EFFECT` `1023`/`1028`/`1038` when `isGlobalEvent()` is true **or** horizontal distance exceeds `thunder_max_unspoofed_distance`, covering servers with `global_sound_events=false` and large custom `*-sound-radius` values.
- **Post-Reload Online Player `xpSeed` Refresh (`EnchantmentRngProtector`, `AntiSeedCrackerPlugin`)**:
  - `initOnlinePlayersRegionSafe()` now also randomizes `xpSeed` for already-online players after `/asc reload`.
- **CSPRNG Loot-Order Shuffle (`LootTableRngProtector`)**:
  - Upgraded Fisher-Yates loot-order shuffle from `ThreadLocalRandom` to `ThreadLocal<SecureRandom>`.

## [6.0.0] - 2026-12-27

### Added
- **Public Developer API (`me.sunsetrqsv.antiseedcracker.api`)**:
  - Registered `AntiSeedCrackerAPI` via Paper/Folia `ServicesManager` (`AntiSeedCrackerAPI.getService()`) with clean lifecycle registration/unregistration, exposing `verifyProtections()`, `verifyProtectionOutcomes()`, `inspectPlayer(UUID)`, `inspectPlayerByName(String)`, `getLastAuditReport()`, and live packet counters without coupling to plugin internals.
  - Added exhaustive Java 25 `sealed interface ProtectionOutcome` (`Passed`, `NativeProtected`, `Warning`, `Failed`, `OptInDisabled`, `Unverified`) for pattern matching without `default` branches.
  - Added Paper/Folia-safe custom events using **Java 25 Flexible Constructor Bodies (JEP 513)** pre-`super` validation: `ReconAlertEvent` (cancellable, fired synchronously on the owning region thread before alerting) and `ProtectionVerifiedEvent` (explicit `isAsync` support).
- **Empirical Security Proof, Fuzzing & Concurrency Torture Suite (`src/test/java/.../security/`)**:
  - `CryptoSecurityEmpiricalTest`: Proves Strict Avalanche Criterion (SAC), monobit uniformity, byte-lane Chi-Square, Bit Independence (BIC), 16,384-world collision resistance, cross-server key isolation, and exhaustive 65,536-input `maskEnchantSeed` uniformity.
  - `CommandUtilFuzzTest`: Deterministic 3,600-case Brigadier fuzzer (1,600 bypass payloads, 1,600 benign Survival commands, 400 structural chaos / 16 KB ReDoS payloads).
  - `StructureReconMonteCarloTest`: 2,000-trial Monte Carlo simulation verifying `<= 0.5%` combined benign FPR across Elytra highways, ocean boating, and End City raiding vs `>= 98%` TPR on multi-type SeedCrackerX hoppers.
  - `ConcurrencyTortureTest`: 16-thread `ExecutorService` + `CyclicBarrier` multi-wave torture test hammering `SeedManager`, `StructureReconMonitor`, `GlobalSoundCoordInterceptor`, `EnchantmentPacketInterceptor`, and `DiagnosticReportGenerator` simultaneously with bitwise golden-value checks.
  - `ApiContractTest`: Verifies sealed `ProtectionOutcome` exhaustive mapping and JEP 513 custom event contracts.
- **Production GitHub Actions CI/CD & JaCoCo Java 25 Coverage**:
  - Added `.github/workflows/ci.yml` (`actions/checkout@v7`, `actions/setup-java@v6` Temurin JDK 25 + Maven cache, `mvn -B clean verify`, JaCoCo coverage summary in `$GITHUB_STEP_SUMMARY`, and `actions/upload-artifact@v7`).
  - Added `jacoco-maven-plugin` `0.8.16` (ASM `9.11.1`, full Java 25 classfile v69 support) with Surefire `@{argLine}` late evaluation.
  - Hardened `maven-compiler-plugin` `3.16.0` with `<parameters>true</parameters>` and `-Xlint:all,-processing,-serial,-missing-explicit-ctor,-this-escape` + `-Xdiags:verbose`.
- **Principal Engineering Documentation**:
  - Added `ARCHITECTURE.md` (Mermaid module graph, Folia/Paper/Netty thread-ownership matrix, Public API Java 25 examples) and `THREAT_MODEL.md` (formal STRIDE analysis, MC `26.3`-`26.4.1` modular `worldgen/material_rule` bedrock boundaries, and empirical proof matrix).

## [5.5.0] - 2026-12-27

### Added
- **Evidence-Backed Live Runtime Verifier (`/asc verify`, `ProtectionVerifier`)**:
  - Executes 8 pure in-memory, non-destructive `<5ms` runtime probes against the live plugin modules and reports honest states (`PASS`, `NATIVE`, `WARNING`, `FAIL`, `OPT-IN`, `UNVERIFIED`) instead of config-boolean theater.
  - Verifies MC `26.4+` native `hashedSeed` removal (`NATIVE`) vs live PacketEvents + HMAC dimension-group parity (`26.1`-`26.3`), live Brigadier bypass payloads (`execute positioned ~~~ run seed`, `execute if score @s run matches 0 run seed`) + benign non-regression, Netty property-3 SGA enchantment mask, distant vs local thunder filtering, honest `OPT-IN` Explorer Map Scrubber state, Recon 2.0 calibration proof, and cached Paper `#14587` worldgen audit.
- **Privacy-Sanitized, XSS-Proof Diagnostic Bundle (`/asc report`, `DiagnosticReportGenerator`)**:
  - Generates a self-contained HTML + JSON diagnostic bundle under `plugins/AntiSeedCracker/reports/` safe to attach to public GitHub issues.
  - Strict allowlist-only DTO: NEVER emits world seeds, `hashedSeed`, `secret.key`, server IPs, OS usernames/paths, player PII/coordinates, full plugin lists, or raw audit logs.
  - Zero-JS static HTML with strict `Content-Security-Policy` (`default-src 'none'`), mandatory HTML entity escaping, Unicode BiDi override stripping, atomic writes, symlink rejection, single-flight lock, cooldowns, and 10-bundle rotation cap.
- **Explainable Recon Intelligence 2.0 + `/asc inspect <PlayerName>` (`StructureReconMonitor`)**:
  - Strictly **alert-only** (never auto-bans or kicks). Computes dual SeedCrackerX liftable (`B_lift/40`) and regular (`B_reg/32`) bit accumulators, Shannon placement entropy, canonical variant collapsing (`village_*`, `shipwreck_beached`, `ocean_ruin_*`), path straightness (`S`), **rotation-invariant circular heading entropy** (`H_tilde`), temporal discovery rate (`lambda`), and navigation/teleport discounts into transparent `NORMAL`, `ELEVATED`, and `SUSPICIOUS` tiers.
  - Folia cross-region safe `/asc inspect <player>` backed by bounded, zero-Bukkit-reference snapshots (`128` max offline cache, `15m` TTL).
- **Bedrock `material_rule` / `noise_settings` Datapack Audit (`WorldConfigAuditor`)**:
  - Scans `<level-name>/datapacks/` (folders and `.zip` archives) for bedrock worldgen overrides that defeat `Nether_Bedrock_Cracker` / `Bedrock Seedcracker (26.3+)`.
- **Granular Permissions**: Added `antiseedcracker.admin.verify`, `antiseedcracker.admin.report`, and `antiseedcracker.admin.inspect` (automatically granted under `antiseedcracker.admin`).

### Security & Compiler Fixes
- **Cross-Account Thunder Strike Anti-Fingerprinting (`GlobalSoundCoordInterceptor`)**: Randomizes `SOUND_EFFECT` packet `seed` and `pitch` (within vanilla `[0.8, 1.0]`) when masking distant thunder (`>128m`), stopping multi-account timing/seed correlation while preserving natural audio.
- **Zero JDK 25 Compiler Warnings (`StructureReconMonitor`)**: Replaced deprecated `PlayerTeleportEvent.TeleportCause.CHORUS_FRUIT` (marked for removal since Paper 1.21.5) with `TeleportCause.CONSUMABLE_EFFECT`.
- **Stricter Paper `#14587` Grading (`WorldConfigAuditor`)**: Dual auto-randomizer bug with `0` generated `feature-seeds.features` now reports `FAIL` in `/asc verify` and caps audit grade at `B` until resolved.
- **Unit Tests**: Added `ProtectionVerifierTest` and `DiagnosticReportGeneratorTest` and expanded `WorldConfigAuditorTest` and `StructureReconMonitorTest`.

## [5.4.0] - 2026-12-27

### Added
- **Zero-Friction Global Sound & Thunder Coordinate Shield (`GlobalSoundCoordInterceptor`)**:
  - Masks exact world coordinates on global `ClientboundLevelEventPacket` (`EFFECT`) events — Wither spawn (`1023`), Ender Dragon death (`1028`), and End Portal activation (`1038`) — to the receiving player's cached position. Sounds play identically with zero gameplay impact while defeating Meteor `SoundLocator`, RusherHack, and Wurst `Coord Logger`.
  - Masks distant lightning thunder (`entity.lightning_bolt.thunder` / `item.trident.thunder`) origins beyond `128` blocks horizontally (`coordinate_protection.thunder_max_unspoofed_distance`) to stop 160,000-block base triangulation while preserving natural local thunder.
  - Added `/asc toggle globalsounds` and `/asc toggle thunder` live controls.
- **`paper-global.yml` ESP & Sanitizer Audit**: `WorldConfigAuditor` now flags non-empty `unsupported-settings.oversized-item-component-sanitizer.dont-sanitize` lists and notes `minecraft:lodestone_tracker` exclusions from item obfuscation.
- **Unit Tests**: Added `GlobalSoundCoordInterceptorTest` and expanded `CommandUtilTest`, `ConfigMigratorTest`, `WorldConfigAuditorTest`, and `StructureReconMonitorTest`.

### Security & Red-Team Fixes
- **Brigadier-Grammar `/execute` Unwrapper (`CommandUtil`)**: Replaced first-`run` scanning with a Brigadier subcommand consumer, closing `/execute if score @s run matches 0 run seed`, `/execute as run run seed`, `/execute store result score @s run run seed`, and `/execute store result storage minecraft:run run int 1 run seed` bypasses without false-flagging `/execute as @s run say run seed`.
- **Same-Tick `AutoEnchant` Macro Closure (`EnchantmentRngProtector`)**: Added `pendingSeedRefresh` synchronous re-randomization on `PrepareItemEnchantEvent` alongside the 1-tick delayed fallback and `PlayerPostRespawnEvent` randomization.
- **Netty-Safe Destination World Resolution (`LoginPacketInterceptor`, `RespawnPacketInterceptor`)**: Read world names directly from `WrapperPlayServerJoinGame#getWorldName()` and `WrapperPlayServerRespawn#getWorldName()` instead of calling `player.getWorld()` on the Netty thread — fixing both the Multiverse old-world seed leak on respawn and Folia cross-region safety.
- **Offhand Navigation-Item Bypass Fix (`StructureReconMonitor`)**: Replaced the blanket `isHoldingNavigationItem` skip with targeted per-structure discounting (`ENDER_EYE` discounts only `stronghold`; maps halve bit weights instead of blinding the monitor), merged `shipwreck` + `shipwreck_beached` into one category to reduce ocean-boating false positives, and added `CHORUS_FRUIT` / `ENDER_PEARL` teleport grace.

### Concurrency & Engineering Improvements
- **Folia-Safe `reload()`**: Synchronized `reload()` with `reloadLock`, moved `DatabaseManager.close()` off the region thread onto async execution, and preserved active `EnchantmentPacketInterceptor` container state across reloads.
- **Memory & Lifecycle Hardening**: Added `PlayerKickEvent` cleanup, purged unloaded worlds from `StructureReconMonitor.visitedStructures`, replaced wholesale `.clear()` cliffs with bounded 25% partial eviction, and scoped fake `/locate` caches by world UUID.
- **Config & Debuggability**: Bumped `config_version` to `6`, preserved YAML comments on migrated keys, switched `ConfigMigrator` to `Files.createTempFile`, and enabled `lines,source` debug symbols in `pom.xml`.

## 5.3.0 - 2026-12-27

### Protocol & Netty Security Fixes
- **Netty-native Enchantment Window State Machine (`EnchantmentPacketInterceptor`)**: Replaced cross-thread Bukkit `InventoryOpenEvent`/`InventoryCloseEvent` tracking with a pure outbound Netty state machine (`OPEN_WINDOW`, `WINDOW_PROPERTY`, `CLOSE_WINDOW`, plus `UserDisconnectEvent` cleanup) keyed by exact `containerId`. Eliminates TOCTOU enchantment-seed leaks between the main thread and Netty event loop and self-heals immediately when a plugin opens a Furnace/Beacon/custom GUI without firing `InventoryCloseEvent`. Correctly handles the MC `26.4` (`Protocol 778`) `minecraft:jukebox` menu ID insertion at index `8`, which shifted `minecraft:enchantment` from ID `13` (`26.1`-`26.3`) to ID `14` (`26.4+`).
- **8-Channel Explorer Map Scrubber (`MapSeedInterceptor`)**: Expanded from 5 to 8 packet channels by adding `SET_CURSOR_ITEM` (`WrapperPlayServerSetCursorItem`), `SET_PLAYER_INVENTORY` (`WrapperPlayServerSetPlayerInventory`), and `ENTITY_EQUIPMENT` (`WrapperPlayServerEntityEquipment`), closing cursor-drag, hotbar-sync, and held-item spying bypasses while remaining opt-in (`enabled: false`) by default.
- **Paper `AsyncTabCompleteEvent` Stealth Hardening (`CommandProtectionListener`)**: Added an `AsyncTabCompleteEvent` listener (and updated `TabCompleteEvent`) to strip blocked seed commands and `/asc`/`/antiseedcracker` completions from Paper's async Brigadier pipeline without touching `/help` or normal Survival commands.

### Auditor, Modrinth v2 & Lifecycle Hardening
- **Deterministic Per-Dimension Paper `#14587` Audit & ESP Tip (`WorldConfigAuditor`, `AdminCommand`)**: Inspects `world/dimensions/minecraft/{overworld,the_nether,the_end}/paper-world.yml` (and legacy `world/paper-world.yml`) to verify whether `feature-seeds.features` actually populated (`> 0` entries), eliminating false `#14587` warnings after admins complete the two-restart workaround. Also checks `config/paper-global.yml` `anticheat.obfuscation.items.enable-item-obfuscation` and surfaces a zero-friction ESP hardening tip in `/asc audit`.
- **Modrinth v2 Update Checker Hardening (`UpdateChecker`)**: Queries `https://api.modrinth.com/v2/project/gQUW81Bf/version?include_changelog=false`, filters client-side for `status == "listed"` and `version_type == "release"`, links to canonical `https://modrinth.com/project/gQUW81Bf`, auto-closes the Java 25 `HttpClient` via try-with-resources, handles HTTP `429` rate limits cleanly, and enforces SemVer pre-release precedence (`5.3.0 > 5.3.0-beta.1`).
- **Lifecycle Safety (`AntiSeedCrackerPlugin`, `DatabaseManager`)**: Guarded `PacketEvents.getAPI().terminate()` with a `packetEventsInitialized` flag to prevent double-termination on aborted startup and made `DatabaseManager.close()` idempotent.

## 5.2.0 - 2026-12-27

### Security & Bypass Fixes
- **Critical Loot-RNG bypass fix (`LootTableRngProtector`)**: Removed the `event.getInventoryHolder() == null` guard on `LootGenerateEvent` that allowed attackers to bypass loot-order shuffling by breaking unopened dungeon/shipwreck/temple chests with an axe. Also added a `BlockDispenseLootEvent` handler to shuffle Trial Chambers Vault, Ominous Vault, and Trial Spawner drops without altering any items.
- **Recursive Bundle & Shulker map scrubbing (`MapSeedInterceptor`)**: Added bounded recursive scrubbing (max depth 4) into `ComponentTypes.BUNDLE_CONTENTS` (`BundleContents`) and `ComponentTypes.CONTAINER` (`ItemContainerContents`) while preserving `ItemStack.EMPTY` slots for MC `26.1+` serialization safety, closing container-nesting bypasses across all 5 packet channels and MC `26.3+` distinct explorer map items.
- **Multi-world stealth fingerprinting fix (`SeedManager`, `LoginPacketInterceptor`, `RespawnPacketInterceptor`)**: Upgraded `HMAC-SHA256` stealth `hashedSeed` derivation to dimension-group scoping (`dimensionGroupKey`), keeping vanilla Overworld/Nether/End triplets identical while assigning distinct restart-stable seeds to independent Multiverse worlds.

### Concurrency & Folia Hardening
- **Folia region-thread safety (`AntiSeedCrackerPlugin`)**: Dispatched online player session re-initialization in `onEnable()` and `reload()` per entity via `FoliaSchedulerUtil.runForEntity(...)` instead of calling `initPlayer()` directly on the caller's thread.
- **Lock-free RNG (`EnchantmentRngProtector`, `EndSpikeProtector`)**: Replaced shared `static final SecureRandom` instances with `ThreadLocal.withInitial(SecureRandom::new)` and `ThreadLocalRandom.current()` to eliminate `NativePRNG` lock contention under multi-region tick load.
- **Chunk-local block access (`EndCityProtector`)**: Replaced `world.getBlockAt(x, y, z)` with `chunk.getBlock(x & 15, y, z & 15)` inside `replaceGlassInBounds`.

### Zero-Friction Detection & Paper 26.4+ Tooling
- **Information-gain & path-geometry recon monitor (`StructureReconMonitor`)**: Added SeedCrackerX per-structure bit weights (`bits~N`), path straightness (`S`) with cardinal/diagonal highway discounting (`+-5 deg` of `45 deg` multiples), and held Explorer Map / Eye of Ender discounting so normal Survival explorers are never false-flagged. Remains strictly alert-only.
- **Dual-format `/asc generate-salts [paper|spigot]` (`WorldConfigAuditor`, `AdminCommand`)**: Auto-detects Paper `26.4+` vs legacy `spigot.yml` and outputs ready-to-paste `structure-seeds.structure-sets.*` (including `minecraft:abandoned_camp`, 32-bit random-spread salts, 64-bit `minecraft:strongholds`, and 64-bit `entities.spawning.slime-chunk-seed`). Also recognizes manually populated Paper `26.4` `structure-sets` (the `#14587` workaround) in `/asc audit`.

## 5.1.0 - 2026-12-27

### Bug Fixes
- **Critical Survival fix (`EnchantmentPacketInterceptor`)**: Restricted `WINDOW_PROPERTY` ID `3` masking strictly to players with an active Enchanting Table window open (`InventoryType.ENCHANTING`), preventing corruption of Furnace/Blast Furnace/Smoker max cook time and Beacon secondary potion effect display (which also use property ID `3`).
- **Command bypass fix (`CommandUtil`)**: Unwrap `/return run` and `/minecraft:return run` chains (including mixed `/execute ... run return run ...` chains) in both `/seed` blocking and `/locate` spoofing.
- **Shutdown cleanup (`AntiSeedCrackerPlugin`)**: Saved PacketEvents listener handles and explicitly unregistered all 4 packet listeners before calling `PacketEvents.getAPI().terminate()`.
- **Deprecated API fix (`StructureReconMonitor`)**: Migrated from deprecated `Registry.STRUCTURE` to `RegistryAccess.registryAccess().getRegistry(RegistryKey.STRUCTURE)` for zero `javac` warnings on Paper/Folia `26.3+`.
- **False-positive & performance fixes (`StructureReconMonitor`)**: Added `event.hasChangedBlock()` fast-path, jump-distance discontinuity guard (`> 32` blocks for `/rtp`, `/warp`, Waystones), Nether roof guard (`Y >= 128`), and Minecraft `26.3`/`26.4` `abandoned_camp` tracking.
- **Memory safety (`DatabaseManager`)**: Replaced `Files.readAllLines` in `getRecentEvents()` with a bounded streaming `ArrayDeque` tail reader so large daily TSV log files cannot spike heap usage.
- **Admin toggle default (`AdminCommand`)**: Fixed `/asc toggle treasuremap` fallback default (`false`, matching `config.yml`).
- **Build hygiene (`pom.xml`)**: Excluded `io.netty:*` from the shaded JAR so Paper's Netty runtime is never shadowed.

### New & Improved
- **Restart-stable stealth `hashedSeed` (`SeedManager`)**: Persists a 256-bit `plugins/AntiSeedCracker/secret.key` (POSIX `0600` when supported) and derives `stealthHashedSeed` and `sessionSalt` via `HMAC-SHA256`, preventing crackers from detecting spoofing across daily server restarts.
- **Paper `26.4` auditor upgrades (`WorldConfigAuditor`)**: Flags exposed Paper `26.4` `entities.spawning.slime-chunk-seed: 987234911` and trivial short numeric `level-seed` values (`|n| < 1,000,000,000`).
- **Expanded 26.3/26.4 map icons (`MapSeedInterceptor`)**: Added `ABANDONED_CAMP`, `ANCIENT_CITY`, `DESERT_PYRAMID`, `MINESHAFT`, `OCEAN_RUIN`, `FORTRESS`, `BASTION`, and `STRONGHOLD` decorations and guaranteed `event.markForReEncode(false)` on unknown `ENTITY_METADATA` types.
- **Repository cleanup**: Removed internal store-copy markdown files from the Git repository (`docs/`) and corrected documentation to accurately describe flat-file TSV audit logging and `WINDOW_PROPERTY` ID `3`.

## 5.0.0 - 2026-12-26
- Full Paper, Purpur, Folia, Leaf, and Canvas `26.1`-`26.4.1` release on Java 25 with shaded PacketEvents `2.15.1` and bStats `3.2.1`.
- Added 5-channel explorer map scrubber, `/asc audit` Paper `26.4` `#14587` detector, `/asc generate-salts`, `/asc logs`, and automatic `config.yml` migration.
