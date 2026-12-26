# Contributing

Bug reports and pull requests are welcome at https://github.com/SunsetRQ7/AntiSeedCracker.

## Setup

- JDK 25
- Maven 3.9+

```bash
mvn test
mvn clean package
```

## Guidelines

- Keep packet listeners non-blocking and lock-free. Never call synchronous Bukkit world/chunk methods from Netty threads.
- Keep Folia compatibility intact: use `FoliaSchedulerUtil` instead of `BukkitScheduler`.
- Any new feature that alters vanilla Survival gameplay should default to `false` in `config.yml`.
- Add unit tests for pure logic changes under `src/test/java`.
