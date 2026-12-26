AntiSeedCracker protects your Minecraft world seed from common seed-cracking tools and audits your server config for missing Paper/Spigot seed protections.

Built for Paper, Purpur, Folia, Leaf, and Canvas `26.1` - `26.4.1` on Java 25. PacketEvents `2.15.1` is shaded and relocated inside the jar, so no extra plugin dependencies are required.

### Features

- **Packet hashedSeed spoofing:** Replaces the 8-byte `hashedSeed` in `JOIN_GAME` and `RESPAWN` packets per player without touching `World.getSeed()`.
- **Command blocking & stealth:** Blocks `/seed`, `/minecraft:seed`, `/getseed`, `/worldseed`, `/mv info`, and nested `/execute ... run ...` chains. Strips blocked commands and `/asc` from non-admin Brigadier command trees and responds with vanilla's unknown-command message when `stealth_mode` is enabled.
- **Enchantment & loot RNG protection:** Re-randomizes player enchantment XP seeds via `SecureRandom` on login and after each enchant, masks enchantment table glyph properties, and shuffles vanilla container loot in-place without affecting custom plugin items.
- **`/locate` spoofing:** Returns fake offset coordinates for `/locate` and `/locatebiome` (staff can opt out with `antiseedcracker.bypass.locate`).
- **Config auditor & salt generator:** Run `/asc audit` to check `paper-world-defaults.yml`, `spigot.yml`, `server.properties`, and datapacks, or `/asc generate-salts` to generate 64-bit structure salts for new worlds.
- **Passive recon alerts:** Logs and alerts online staff on rapid structure-hopping or repeated blocked seed command attempts without kicking or banning players.
- **Optional gameplay-altering modules (off by default):** Buried treasure / cartographer map marker scrubbing, Eye of Ender redirection, End spike/city obfuscation, and slime chunk suppression are all disabled by default so normal Survival gameplay works as expected.

> **Note:** Packet spoofing stops casual seed crackers, while Paper's built-in `structure-seeds` and `feature-seeds` in `config/paper-world-defaults.yml` are required on fresh worlds to stop structure-based solvers. Run `/asc audit` after installing to check your setup.

### Commands & Permissions

- `/asc audit` (`antiseedcracker.admin.status`)
- `/asc generate-salts` (`antiseedcracker.admin.status`)
- `/asc status`, `/asc stats`, `/asc logs`, `/asc info` (`antiseedcracker.admin.status`)
- `/asc reload`, `/asc toggle <module>` (`antiseedcracker.admin.manage`)
- Bypass nodes (all `default: false` except `bypass.recon`): `antiseedcracker.bypass.seed`, `antiseedcracker.bypass.locate`, `antiseedcracker.bypass.eye`, `antiseedcracker.bypass.recon`

### Links

- Source & Issue Tracker: https://github.com/SunsetRQ7/AntiSeedCracker
- bStats: https://bstats.org/plugin/bukkit/AntiSeedCracker/32378
