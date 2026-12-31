package me.sunsetrqsv.antiseedcracker.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

final class ConfigMigratorTest {

    @Test
    void migratesLegacyConfigToV6PreservingCustomValuesAndFixingModrinthId(@TempDir Path tempDir) throws Exception {
        Path cfgFile = tempDir.resolve("config.yml");
        String legacyYaml = """
                seed_obfuscation:
                  intercept_login: false
                update_checker:
                  enabled: true
                  modrinth_id: "YOUR_MODRINTH_PROJECT_ID"
                structure_recon_monitor:
                  threshold: 9
                """;
        Files.writeString(cfgFile, legacyYaml, StandardCharsets.UTF_8);

        String defaultYaml = """
                config_version: 6
                stealth_mode: true
                seed_obfuscation:
                  intercept_login: true
                  rotate_on_respawn: false
                coordinate_protection:
                  spoof_global_sounds: true
                  spoof_distant_thunder: true
                  thunder_max_unspoofed_distance: 128
                update_checker:
                  enabled: true
                  modrinth_id: "gQUW81Bf"
                structure_recon_monitor:
                  threshold: 6
                  teleport_grace_seconds: 5
                """;

        boolean migrated = ConfigMigrator.migrateIfNeeded(
                cfgFile.toFile(),
                new ByteArrayInputStream(defaultYaml.getBytes(StandardCharsets.UTF_8)),
                Logger.getAnonymousLogger());
        assertTrue(migrated);

        // Verify timestamped backup was created
        long backups = Files.list(tempDir)
                .filter(p -> p.getFileName().toString().startsWith("config.yml.backup-v0-"))
                .count();
        assertEquals(1, backups);

        // Verify existing user choices were preserved while new v6 keys & Modrinth ID were applied
        YamlConfiguration updated = YamlConfiguration.loadConfiguration(cfgFile.toFile());
        assertEquals(ConfigMigrator.CURRENT_VERSION, updated.getInt("config_version"));
        assertFalse(updated.getBoolean("seed_obfuscation.intercept_login"));
        assertEquals(9, updated.getInt("structure_recon_monitor.threshold"));
        assertEquals(5, updated.getInt("structure_recon_monitor.teleport_grace_seconds"));
        assertTrue(updated.getBoolean("stealth_mode"));
        assertTrue(updated.getBoolean("coordinate_protection.spoof_global_sounds"));
        assertTrue(updated.getBoolean("coordinate_protection.spoof_distant_thunder"));
        assertEquals(128, updated.getInt("coordinate_protection.thunder_max_unspoofed_distance"));
        assertEquals("gQUW81Bf", updated.getString("update_checker.modrinth_id"));

        // Second run must be a no-op (idempotent)
        boolean secondRun = ConfigMigrator.migrateIfNeeded(
                cfgFile.toFile(),
                new ByteArrayInputStream(defaultYaml.getBytes(StandardCharsets.UTF_8)),
                Logger.getAnonymousLogger());
        assertFalse(secondRun);
    }

    @Test
    void bundledDefaultConfigMatchesLegacyParityAndV6Protections() throws Exception {
        try (var stream = getClass().getClassLoader().getResourceAsStream("config.yml")) {
            assertNotNull(stream, "Bundled config.yml must be on test classpath");
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(
                    new java.io.InputStreamReader(stream, StandardCharsets.UTF_8));
            PluginConfig cfg = new PluginConfig(yaml);

            assertEquals(ConfigMigrator.CURRENT_VERSION, yaml.getInt("config_version"));
            assertTrue(cfg.isStealthMode());
            assertTrue(cfg.isInterceptLogin());
            assertTrue(cfg.isInterceptRespawn());
            assertTrue(cfg.isSpoofGlobalSounds());
            assertTrue(cfg.isSpoofDistantThunder());
            assertTrue(cfg.isEnchantmentRngEnabled());
            assertTrue(cfg.isLootRngEnabled());
            assertFalse(cfg.isEndSpikesEnabled());
            assertTrue(cfg.isEndSpikesModifyWorld());
            assertFalse(cfg.isEndCitiesEnabled());
            assertTrue(cfg.isEndCitiesModifyWorld());
            assertFalse(cfg.isEyeOfEnderEnabled());
            assertFalse(cfg.isTreasureMapProtectionEnabled());
            assertFalse(cfg.isSlimeChunkObfuscationEnabled());
            assertEquals("gQUW81Bf", cfg.getModrinthProjectId());
        }
    }
}
