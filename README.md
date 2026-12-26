# AntiSeedCracker

World seed protection and server config auditor for Paper, Purpur, Folia, Leaf, and Canvas servers running Minecraft 26.1 through 26.4.1 (Java 25).

## Downloads

- Modrinth: https://modrinth.com/plugin/antiseedcracker
- GitHub Releases: https://github.com/SunsetRQ7/AntiSeedCracker/releases

## Requirements

- Paper, Purpur, Folia, Leaf, or Canvas `26.1` - `26.4.1`
- Java 25
- No external plugin dependencies (PacketEvents 2.15.1 is shaded and relocated)

## What it does

- Spoofs the `hashedSeed` field in `JOIN_GAME` and `RESPAWN` packets per player without mutating `World.getSeed()`.
- Blocks `/seed`, `/minecraft:seed`, `/getseed`, `/worldseed`, `/mv info`, and nested `/execute ... run ...` chains, and strips them from Brigadier command trees and tab completion.
- In `stealth_mode` (default `true`), hides `/asc` and `/antiseedcracker` from non-admins and responds with vanilla's unknown-command message.
- Re-randomizes player enchantment XP seeds via `SecureRandom` on login and one tick after each enchant, and masks enchantment table glyph properties (`WINDOW_PROPERTY` IDs 4-6).
- Shuffles newly generated vanilla container loot in-place (`LootGenerateEvent`) without touching plugin-generated loot or custom item metadata.
- Spoofs `/locate` and `/locatebiome` output per player (opt-out per staff member via `antiseedcracker.bypass.locate`).
- Monitors rapid structure-hopping and repeated seed command probing, alerting online staff and logging to SQLite (no automatic kicks or bans).
- Runs `/asc audit` against `paper-world-defaults.yml`, `spigot.yml`, `server.properties`, and loaded datapacks, and provides `/asc generate-salts` to print fresh 64-bit structure salts for new worlds.
- Optional opt-in modules (all `false` by default so normal Survival gameplay is untouched): Eye of Ender redirection, buried treasure and cartographer map marker/component scrubbing, End spike/city obfuscation, and slime chunk spawn suppression.

## Note on Paper world config

Packet-level seed spoofing stops casual seed crackers, while Paper's own `structure-seeds` and `feature-seeds` in `config/paper-world-defaults.yml` stop dedicated structure/dungeon solvers on new worlds. Run `/asc audit` after installing to see what is configured on your server.

If you are on Paper 26.4 builds 57-64, note PaperMC/Paper#14587: enabling both `feature-seeds.generate-random-seeds-for-all` and `structure-seeds.generate-random-seeds-for-all` together can cause `feature-seeds` to be skipped until Paper fixes that bug.

## Commands

| Command | Permission | Description |
| :--- | :--- | :--- |
| `/asc audit` | `antiseedcracker.admin.status` | Audit Paper/Spigot/server config and print grade |
| `/asc generate-salts` | `antiseedcracker.admin.status` | Generate random 64-bit structure salts for a new world |
| `/asc status` | `antiseedcracker.admin.status` | Show enabled modules and active session count |
| `/asc stats` | `antiseedcracker.admin.status` | Show SQLite event counts |
| `/asc logs [limit]` | `antiseedcracker.admin.status` | Show recent logged events |
| `/asc reload` | `antiseedcracker.admin.manage` | Reload `config.yml` |
| `/asc toggle <module>` | `antiseedcracker.admin.manage` | Toggle a module at runtime |

Bypass permissions (all `default: false` except `bypass.recon` which is `default: op`):
`antiseedcracker.bypass.seed`, `antiseedcracker.bypass.locate`, `antiseedcracker.bypass.eye`, `antiseedcracker.bypass.recon`.

## Building from source

Requires JDK 25 and Apache Maven 3.9+.

```bash
git clone https://github.com/SunsetRQ7/AntiSeedCracker.git
cd AntiSeedCracker
mvn clean package
```

The shaded jar is written to `target/AntiSeedCracker-5.0.0.jar`.

## License

MIT. See [LICENSE](LICENSE).
