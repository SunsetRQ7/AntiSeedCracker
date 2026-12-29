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
- Core anti-seed-cracking protections default to `true` in `config.yml`, while aggressive gameplay-altering options (such as `slime_chunk_obfuscation`) default to `false`.
- Add unit tests for pure logic changes under `src/test/java`.
