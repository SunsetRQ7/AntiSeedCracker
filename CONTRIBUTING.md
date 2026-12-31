# Contributing

Bug reports and pull requests are welcome at https://github.com/SunsetRQ7/AntiSeedCracker.

## Setup

- JDK 25 (compiled with `--release 21` for Java 21+ runtime compatibility)
- Gradle Wrapper (`./gradlew`)

```bash
./gradlew clean check assemble --no-daemon
```

This runs all JUnit 5 suites across `:common` and `:bukkit`, verifies relocated classes and Java 21 bytecode in both universal JARs, and outputs:
- `bukkit/build/libs/AntiSeedCracker-<version>-Bukkit.jar`
- `sponge/build/libs/AntiSeedCracker-<version>-Sponge.jar`

## Guidelines

- Keep packet listeners non-blocking and lock-free. Never call synchronous world or chunk methods from Netty threads.
- Keep Folia compatibility intact: use `FoliaSchedulerUtil` instead of `BukkitScheduler`.
- Preserve Adventure 4 and 5 binary compatibility (avoid `TextComponent.Builder#build()`).
- Keep stealth and anti-oracle invariants intact: avoid constant fake values that let clients fingerprint the plugin.
- Keep chat output concise (10 lines or fewer per screen) and use `AscTheme` tokens so Bukkit, Sponge, and HTML reports stay visually consistent.
- Add unit tests under `common/src/test/java` or `bukkit/src/test/java` for logic changes and keep `./gradlew clean check assemble` warning-free.
