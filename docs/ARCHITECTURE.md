# AntiSeedCracker Architecture (`v6.7.0`)

AntiSeedCracker is a multi-layer, Folia-native, zero-friction seed and coordinate protection platform for Paper, Purpur, Folia, Leaf, and Canvas `26.1`–`26.4.1` running on **Java 25**.

## Design Principles

1. **Balanced Default Hardening with Instant Toggles**: Core stealth layers, Explorer Map Scrubber, End Spikes, End Cities, and Eye of Ender redirection are enabled by default (all individually toggleable via `/asc toggle <feature>`), while underground Slime Chunk suppression remains strictly opt-in (`false`).
2. **Alert-Only Behavioral Detection**: Recon Intelligence 2.0 never auto-bans, kicks, or throttles players. Staff receive explainable telemetry via `/asc inspect <player>` and third-party plugins can intercept `ReconAlertEvent`.
3. **Strict Thread Ownership (Paper, Folia, Netty)**: Netty packet interceptors never invoke Bukkit region-bound APIs (`player.getWorld()`, `player.getLocation()`, `chunk.getStructures()`). All cross-thread state uses immutable snapshots, `ConcurrentHashMap`, `LongAdder`, or `AtomicBoolean`.
4. **Evidence Over Config Booleans**: `/asc verify` executes 9 non-destructive `<10ms` runtime probes against live module logic and reports honest states (`PASS`, `NATIVE`, `WARNING`, `FAIL`, `OPT-IN`, `UNVERIFIED`).

## Module Topology

```mermaid
graph TD
    Plugin["AntiSeedCrackerPlugin (Lifecycle + ServicesManager)"]
    API["Public API (AntiSeedCrackerAPI + ProtectionOutcome + Events)"]
    Netty["Netty Pipeline (PacketEvents 2.15.1 Shaded)"]
    Region["Region Listeners (Paper / Folia Entity & Chunk Threads)"]
    Async["Async Workers (Audit, Report, DB, UpdateChecker)"]
    SeedMgr["SeedManager (256-bit secret.key + HMAC-SHA256)"]

    Plugin --> API
    Plugin --> Netty
    Plugin --> Region
    Plugin --> Async
    Plugin --> SeedMgr

    Netty --> SeedMgr
    Region --> SeedMgr
    API --> Region
    API --> Netty
    API --> Async
```

## Thread-Ownership & Concurrency Matrix

| Component | Owning Thread(s) | Shared State Primitives | Cross-Thread Contract |
| --- | --- | --- | --- |
| `SeedManager` | Netty I/O, Region, Global, Async | `ConcurrentHashMap`, immutable `byte[] secretKey`, `ThreadLocalRandom` | Lock-free reads/writes; per-call `Mac.getInstance("HmacSHA256")` (never shared mutable `Mac`). |
| `LoginPacketInterceptor` / `RespawnPacketInterceptor` | Netty I/O | Reads `WrapperPlayServerJoinGame#getWorldName()` directly | Zero Bukkit `World`/`Player` calls on Netty threads. Auto-skips on MC `26.4+` (`hashedSeed` removed natively). |
| `EnchantmentPacketInterceptor` | Netty I/O | `ConcurrentHashMap<UUID, Integer>` + `LongAdder` | Tracks `OPEN_WINDOW` / `WINDOW_PROPERTY` / `CLOSE_WINDOW` purely on outbound Netty pipeline; eliminates Bukkit-to-Netty TOCTOU races. |
| `GlobalSoundCoordInterceptor` | Netty I/O (read) + Entity Region (write) | `ConcurrentHashMap<UUID, int[]>` + `LongAdder` | Entity listeners push `[x, y, z]` into cache; Netty threads read cached coordinates only. |
| `StructureReconMonitor` | Entity Region (write) + Any Thread (`/asc inspect`) | `ConcurrentHashMap`, per-player `synchronized (history)`, bounded `latestSnapshots` (`128` cap, `15m` TTL) | Zero Bukkit entity/world references in snapshots; fires cancellable `ReconAlertEvent` synchronously on owning region thread. |
| `DiagnosticReportGenerator` | Caller Thread (in-memory snapshot) + AsyncScheduler (DB stats + disk I/O) | `AtomicBoolean` single-flight lock, `AtomicLong` cooldowns, immutable `ReportSnapshot` | Captures memory-only allowlist DTO on caller thread; enriches `DatabaseManager` stats and performs atomic temp-file writes off-thread. |
| `WorldConfigAuditor` | AsyncScheduler | Immutable `AuditReport` record published via `volatile` field | Read-only filesystem scan of `server.properties`, `spigot.yml`, `config/paper-*.yml`, and `<world>/datapacks/`. |
| `AntiSeedCrackerPlugin#reload()` | Command Thread | `synchronized (reloadLock)` | Serializes listener teardown/re-registration and closes old DB handles asynchronously. |

## Public Developer API (`me.sunsetrqsv.antiseedcracker.api`)

AntiSeedCracker registers `AntiSeedCrackerAPI` with Bukkit's `ServicesManager` on enable and unregisters it cleanly on disable. Downstream plugins should depend on the interface rather than `AntiSeedCrackerPlugin`.

### Retrieving the Service & Exhaustive Java 25 Pattern Matching

```java
import me.sunsetrqsv.antiseedcracker.api.AntiSeedCrackerAPI;
import me.sunsetrqsv.antiseedcracker.api.ProtectionOutcome;

AntiSeedCrackerAPI.getService().ifPresent(api -> {
    for (ProtectionOutcome outcome : api.verifyProtectionOutcomes()) {
        switch (outcome) {
            case ProtectionOutcome.Passed p          -> log("PASS: " + p.label());
            case ProtectionOutcome.NativeProtected n -> log("NATIVE: " + n.label());
            case ProtectionOutcome.Warning w         -> warn("WARN: " + w.summary());
            case ProtectionOutcome.Failed f          -> alert("FAIL: " + f.summary());
            case ProtectionOutcome.OptInDisabled o   -> debug("OPT-IN: " + o.label());
            case ProtectionOutcome.Unverified u      -> debug("UNVERIFIED: " + u.label());
        }
    }
});
```

### Listening to Custom Events (`ReconAlertEvent` & `ProtectionVerifiedEvent`)

Both events use Java 25 Flexible Constructor Bodies (JEP 513) to enforce non-null invariants before `super(...)` and honor Paper/Folia `isAsync` semantics:

```java
import me.sunsetrqsv.antiseedcracker.api.event.ReconAlertEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;

public final class DiscordWebhookBridge implements Listener {
    @EventHandler(ignoreCancelled = true)
    public void onReconAlert(ReconAlertEvent event) {
        // Safe to forward immutable primitives/records to an async webhook queue.
        double score = event.getEvaluation().score();
        String player = event.getPlayerName();
        // event.setCancelled(true); // Optionally suppress in-game broadcast
    }
}
```
