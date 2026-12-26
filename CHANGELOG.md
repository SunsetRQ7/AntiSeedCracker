# Changelog

## 5.0.0 - 2026-12-26

### Added
- Support for Minecraft 26.2, 26.3, 26.4, and 26.4.1 by updating shaded PacketEvents to 2.15.1.
- Automatic `config.yml` migrator (`config_version: 5`) with timestamped backups and atomic writes; also fixes the old `YOUR_MODRINTH_PROJECT_ID` placeholder to `gQUW81Bf`.
- `/asc audit` command and startup check for `paper-world-defaults.yml`, `spigot.yml`, `server.properties` (`level-seed` entropy), and loaded datapacks.
- `/asc generate-salts` command to generate random 64-bit structure salts for fresh worlds.
- `stealth_mode` (default `true`): hides `/asc` and `/antiseedcracker` from non-admin Brigadier command trees and returns vanilla's unknown-command message on blocked commands.
- Separate `command_protection.block_console_seed` (default `false`) and `command_protection.block_rcon_seed` (default `true`) options.
- `enchantment_rng.mask_window_property` to mask enchantment table glyph hints (`WINDOW_PROPERTY` IDs 4-6) and 1-tick delayed post-enchant XP seed re-randomization.
- Optional `treasure_map_protection` scrubbing across item components (`MAP_DECORATIONS`), merchant offers, entity metadata, and `MAP_DATA`.
- Teleport grace window and Creative/Spectator exclusion on `structure_recon_monitor`.
- Bypass permissions: `antiseedcracker.bypass.seed`, `antiseedcracker.bypass.locate`, `antiseedcracker.bypass.eye`, `antiseedcracker.bypass.recon`.

### Changed
- `treasure_map_protection.enabled` now defaults to `false` (opt-in) so normal Survival treasure/cartographer maps and custom image-map plugins (such as ImageFrame) are not broken out of the box.
- `seed_obfuscation.rotate_on_respawn` now defaults to `false` so the spoofed `hashedSeed` stays consistent per session.
- `LootTableRngProtector` skips plugin-generated fills (`event.isPlugin()`), checks for null loot tables, and falls back cleanly on unmodifiable loot lists.
- Added `softdepend` entries in `plugin.yml` for ProtocolLib, ProtocolSupport, ViaVersion, ViaBackwards, ViaRewind, Geyser-Spigot, and floodgate.
- Clean plugin shutdown: cancels Folia/Paper scheduled tasks and calls `metrics.shutdown()`.

### Fixed
- Fixed `NoClassDefFoundError: net/kyori/examination/Examinable` on Leaf and Paper 26.2-26.4 by relocating Kyori `examination`, `option`, and text serializers in `pom.xml` (#2).
- Fixed Paper 26.3+ `NMS_ITEM_STACK_CLASS` NPE by bumping PacketEvents to 2.15.1 (#5, #6).
- Fixed `RemoteServerCommandEvent` firing both the console and RCON handlers.
- Fixed chunk loading on `StructureReconMonitor` by checking `isChunkLoaded` before reading chunk structures.
- Fixed `/locate` permission check and added `antiseedcracker.bypass.locate` (#3).

## 3.5.0.2 - 2026-07-24

- Previous Modrinth release targeting Paper/Purpur/Folia 26.1.
