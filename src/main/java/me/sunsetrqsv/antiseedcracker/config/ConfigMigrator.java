package me.sunsetrqsv.antiseedcracker.config;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.logging.Logger;

/**
 * Non-destructive config migrator for upgrades from legacy 3.x/4.x/5.x installations to 5.4.0.
 * Creates a timestamped backup before adding missing keys, copies default comments onto newly
 * added keys, replaces the legacy Modrinth ID placeholder, and writes atomically via a unique
 * temp file so customized values are never lost.
 */
public final class ConfigMigrator {

    public static final int CURRENT_VERSION = 6;
    static final String LEGACY_MODRINTH_PLACEHOLDER = "YOUR_MODRINTH_PROJECT_ID";
    static final String REAL_MODRINTH_ID            = "gQUW81Bf";

    private ConfigMigrator() {}

    public static boolean migrateIfNeeded(File configFile, InputStream defaultConfigStream, Logger logger) {
        if (configFile == null || !configFile.isFile() || defaultConfigStream == null) {
            return false;
        }

        YamlConfiguration current = new YamlConfiguration();
        try {
            current.load(configFile);
        } catch (InvalidConfigurationException | IOException e) {
            if (logger != null) {
                logger.warning("[AntiSeedCracker] Config migration skipped because config.yml could not be parsed: "
                        + e.getMessage());
            }
            return false;
        }
        int existingVersion = current.getInt("config_version", 0);
        String currentModrinthId = current.getString("update_checker.modrinth_id", "");
        boolean needsModrinthFix = LEGACY_MODRINTH_PLACEHOLDER.equals(currentModrinthId);

        if (existingVersion >= CURRENT_VERSION && !needsModrinthFix) {
            return false;
        }

        YamlConfiguration defaults = YamlConfiguration.loadConfiguration(
                new InputStreamReader(defaultConfigStream, StandardCharsets.UTF_8));

        Path tmpPath = null;
        try {
            Path cfgPath = configFile.toPath();
            Path backupPath = cfgPath.resolveSibling(
                    "config.yml.backup-v" + existingVersion + "-" + System.currentTimeMillis() + ".yml");
            Files.copy(cfgPath, backupPath, StandardCopyOption.REPLACE_EXISTING);

            for (String key : defaults.getKeys(true)) {
                if (!defaults.isConfigurationSection(key) && !current.contains(key)) {
                    current.set(key, defaults.get(key));
                    copyCommentsIfPresent(defaults, current, key);
                }
            }

            if (needsModrinthFix) {
                current.set("update_checker.modrinth_id", REAL_MODRINTH_ID);
            }
            current.set("config_version", CURRENT_VERSION);

            Path parentDir = cfgPath.getParent();
            tmpPath = Files.createTempFile(parentDir != null ? parentDir : Path.of("."), "config-", ".yml.tmp");
            current.save(tmpPath.toFile());
            try {
                Files.move(tmpPath, cfgPath,
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicUnsupported) {
                Files.move(tmpPath, cfgPath, StandardCopyOption.REPLACE_EXISTING);
            }
            tmpPath = null;

            if (logger != null) {
                logger.info("[AntiSeedCracker] Migrated config.yml from v" + existingVersion
                        + " to v" + CURRENT_VERSION + " (backup: " + backupPath.getFileName() + ").");
            }
            return true;
        } catch (IOException e) {
            if (tmpPath != null) {
                try {
                    Files.deleteIfExists(tmpPath);
                } catch (IOException ignored) { }
            }
            if (logger != null) {
                logger.warning("[AntiSeedCracker] Config migration skipped due to I/O error: " + e.getMessage());
            }
            return false;
        }
    }

    private static void copyCommentsIfPresent(YamlConfiguration defaults, YamlConfiguration current, String key) {
        try {
            List<String> comments = defaults.getComments(key);
            if (!comments.isEmpty()) {
                current.setComments(key, comments);
            }
            List<String> inlineComments = defaults.getInlineComments(key);
            if (!inlineComments.isEmpty()) {
                current.setInlineComments(key, inlineComments);
            }
        } catch (Exception ignored) { }
    }
}
