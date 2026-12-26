Sorry for the gap since 3.5.0.2. Personal matters kept me away from updating the repo for a few months, so thanks for your patience and for the bug reports and PRs in the meantime.

## Highlights

- **MC 26.1 - 26.4.1 support:** Updated shaded PacketEvents to `2.15.1` (Java 25, Paper / Purpur / Folia / Leaf / Canvas). Fixes #5 and #6.
- **Fixed Leaf / Paper `Examinable` crash:** Relocated `net.kyori.examination`, `net.kyori.option`, and `net.kyori.adventure.text.serializer` in `pom.xml`. Fixes #2.
- **Automatic config migration:** Backs up existing `3.5.x` configs, adds new `v5` keys without overwriting your choices, and replaces `YOUR_MODRINTH_PROJECT_ID` with `gQUW81Bf`.
- **Better defaults for Survival SMPs:**
  - `treasure_map_protection.enabled` is now `false` by default (opt-in) so buried treasure maps, cartographer maps, and ImageFrame maps work normally.
  - Local server console `/seed` is allowed by default (`block_console_seed: false`), while RCON stays blocked (`block_rcon_seed: true`), fixing double-handling of `RemoteServerCommandEvent`.
  - Added bypass permissions (`antiseedcracker.bypass.seed`, `locate`, `eye`, `recon`).
- **Stealth & RNG hardening:**
  - `stealth_mode: true` hides `/asc` from non-admin Brigadier command trees and returns vanilla's unknown-command message.
  - `seed_obfuscation.rotate_on_respawn` defaults to `false` for session-stable spoofed hashes.
  - `EnchantmentRngProtector` schedules post-enchant seed re-randomization 1 tick after `EnchantItemEvent` and masks `WINDOW_PROPERTY` glyph hints.
  - `LootTableRngProtector` ignores plugin-triggered fills and handles unmodifiable loot lists safely.
- **Admin utilities:** Added `/asc audit` and `/asc generate-salts`.

## Upgrading from 3.5.x

Drop `AntiSeedCracker-5.0.0.jar` into `plugins/` and restart. Your existing `config.yml` will be backed up and migrated automatically.
