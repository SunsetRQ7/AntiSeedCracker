AntiSeedCracker protects your Minecraft world seed from common seed-cracking tools and audits your server config for missing Paper/Spigot seed protections.

Built by `SunsetRQ7_` for Paper, Purpur, Folia, Leaf, and Canvas `26.1`-`26.4.1` on Java 25. PacketEvents `2.15.1` and bStats `3.2.1` are shaded and relocated inside the single plugin JAR, so you do not need to install any separate dependency plugins.

### Features

- Packet `hashedSeed` spoofing: Replaces the 8-byte `hashedSeed` in `JOIN_GAME` and `RESPAWN` packets per dimension group on `26.1`-`26.3` without touching `World.getSeed()` (automatically skips on `26.4+`).
- Command blocking & stealth: Blocks `/seed`, `/minecraft:seed`, `/getseed`, `/worldseed`, `/mv info`, and nested `/execute ... run ...` / `/return run ...` chains. Strips blocked commands and `/asc` from non-admin Brigadier command trees and tab completion.
- Enchantment & loot RNG protection: Re-randomizes player enchantment XP seeds via `SecureRandom`, masks enchantment table glyph properties at the Netty layer, and shuffles vanilla chest/vault loot order without changing item drops.
- `/locate` spoofing: Returns restart-stable, vanilla-formatted fake coordinates for valid `/locate` and `/locatebiome` queries (bypassable via `antiseedcracker.bypass.locate`).
- Config auditor & salt generator: Run `/asc audit` to inspect `paper-world-defaults.yml`, `paper-global.yml`, `spigot.yml`, `server.properties`, and bedrock datapacks, or `/asc generate-salts` to generate 64-bit structure salts for fresh worlds.
- Passive recon monitor: Alerts online staff on rapid multi-structure recon flights or repeated command probing without kicking or banning players. Inspect details with `/asc inspect <player>`.
- Live runtime verifier & diagnostic reports: Run `/asc verify` for 8 in-memory checks (`<5ms`) and `/asc report` to export a privacy-sanitized HTML + JSON bundle for issue reports.
- Global sound & distant thunder shield: Masks Wither (`1023`), Ender Dragon (`1028`), End Portal (`1038`), and distant thunder (`>128m`) origins while keeping nearby local audio untouched.
- Public developer API (`ServicesManager`): Exposes `AntiSeedCrackerAPI`, Java 25 `sealed` `ProtectionOutcome`, and Paper/Folia-safe `ReconAlertEvent` + `ProtectionVerifiedEvent`.
- World & map protections: 8-channel explorer map scrubbing (including `26.3+` Abandoned Camp maps and nested Bundles/Shulkers), restart-stable Eye of Ender redirection, and End spike/city obfuscation are enabled by default and individually toggleable via `/asc toggle <feature>`. Underground slime chunk suppression is opt-in (`false`).

> **Note:** Packet spoofing stops casual seed crackers, while Paper's `structure-seeds` and `feature-seeds` in `config/paper-world-defaults.yml` are required on fresh worlds to stop structure-based solvers. Run `/asc audit` after installing to check your setup.

### Commands & Permissions

- `/asc verify` (`antiseedcracker.admin.verify`)
- `/asc report` (`antiseedcracker.admin.report`)
- `/asc inspect <player>` (`antiseedcracker.admin.inspect`)
- `/asc audit` (`antiseedcracker.admin.status`)
- `/asc generate-salts` (`antiseedcracker.admin.status`)
- `/asc status`, `/asc stats`, `/asc logs`, `/asc info` (`antiseedcracker.admin.status`)
- `/asc reload`, `/asc toggle <module>` (`antiseedcracker.admin.manage`)
- Bypass nodes (all `default: false` except `bypass.recon`): `antiseedcracker.bypass.seed`, `antiseedcracker.bypass.locate`, `antiseedcracker.bypass.eye`, `antiseedcracker.bypass.recon`

### Links

- Author: `SunsetRQ7_`
- Source & Issue Tracker: https://github.com/SunsetRQ7/AntiSeedCracker
- bStats: https://bstats.org/plugin/bukkit/AntiSeedCracker/32378
- License: GPL-3.0-only (no later editions)
