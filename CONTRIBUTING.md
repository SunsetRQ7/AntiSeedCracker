# Contributing

Bug reports and pull requests are welcome at https://github.com/SunsetRQ7/AntiSeedCracker.

## Setup

- JDK 25
- Maven 3.9+

```bash
mvn -B clean verify
```

`mvn verify` runs unit tests, `ShadedJarIntegrityIT` bytecode verification on the shaded JAR, and JaCoCo coverage reporting.

## Guidelines

- Keep packet listeners non-blocking and lock-free. Never call synchronous Bukkit world/chunk methods from Netty threads.
- Keep Folia compatibility intact: use `FoliaSchedulerUtil` instead of `BukkitScheduler`.
- Preserve Adventure 4 and 5 binary compatibility (avoid `TextComponent.Builder#build()`).
- Keep stealth and anti-oracle invariants intact: avoid constant fake values that let clients fingerprint the plugin.
- Add unit tests under `src/test/java` for pure logic changes and keep `mvn -B clean verify` warning-free.
