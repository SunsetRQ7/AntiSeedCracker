Sorry for the quiet stretch since 3.5.0.2. I was tied up with personal matters for the past few months and couldn't get this release out sooner, so thanks for sticking with the plugin in the meantime.

### What's new in 5.0.0

- **Minecraft 26.2, 26.3, 26.4, and 26.4.1 support:** Updated shaded PacketEvents to `2.15.1` (fixes the Paper 26.3 `NMS_ITEM_STACK_CLASS` crash).
- **Fixed Leaf / Paper 26.2-26.4 startup crash:** Relocated Kyori `examination`, `option`, and text serializers to fix `NoClassDefFoundError: net/kyori/examination/Examinable` (#2).
- **Automatic config migration:** Upgrades `3.5.x` configs cleanly with a timestamped backup and fixes the old `YOUR_MODRINTH_PROJECT_ID` placeholder to `gQUW81Bf`.
- **Stealth defaults & zero Survival friction:**
  - `stealth_mode: true` hides `/asc` from non-admins and returns vanilla's unknown-command message on blocked commands.
  - `treasure_map_protection.enabled` now defaults to `false` (opt-in) so normal Survival treasure/cartographer maps and custom image-map plugins (like ImageFrame) keep working normally.
  - Local console `/seed` is allowed by default (`command_protection.block_console_seed: false`), while RCON stays blocked (`block_rcon_seed: true`).
  - Added `antiseedcracker.bypass.seed`, `antiseedcracker.bypass.locate`, `antiseedcracker.bypass.eye`, and `antiseedcracker.bypass.recon` permissions.
- **New admin tools:** `/asc audit` checks your Paper/Spigot world seed config and `level-seed` entropy; `/asc generate-salts` prints fresh 64-bit structure salts for new worlds.
- **RNG & Folia fixes:** Post-enchant XP seed re-randomization now runs 1 tick after `EnchantItemEvent`, `WINDOW_PROPERTY` enchantment glyphs can be masked, `LootTableRngProtector` skips plugin-triggered loot fills, and Folia tasks + bStats shut down cleanly on disable.

Full changelog: https://github.com/SunsetRQ7/AntiSeedCracker/blob/main/CHANGELOG.md
