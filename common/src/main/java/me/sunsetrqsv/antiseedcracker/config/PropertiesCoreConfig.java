package me.sunsetrqsv.antiseedcracker.config;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.logging.Logger;

/**
 * Lightweight, zero-dependency {@link CoreConfig} backed by a standard {@code .properties} file
 * for Sponge deployments.
 */
public final class PropertiesCoreConfig implements CoreConfig {

    private final Path filePath;
    private final Properties props = new Properties();

    public PropertiesCoreConfig(Path filePath, Logger logger) {
        this.filePath = filePath;
        load(logger);
    }

    public synchronized void load(Logger logger) {
        props.clear();
        applyDefaults();
        if (Files.isRegularFile(filePath)) {
            try (InputStream in = Files.newInputStream(filePath)) {
                props.load(in);
            } catch (IOException e) {
                if (logger != null) {
                    logger.warning("Failed to read " + filePath.getFileName() + ": " + e.getMessage());
                }
            }
        } else {
            save(logger);
        }
    }

    public synchronized void save(Logger logger) {
        try {
            Path parent = filePath.getParent();
            if (parent != null) Files.createDirectories(parent);
            try (OutputStream out = Files.newOutputStream(filePath)) {
                props.store(out, "AntiSeedCracker Core Configuration (Sponge)");
            }
        } catch (IOException e) {
            if (logger != null) {
                logger.warning("Failed to write " + filePath.getFileName() + ": " + e.getMessage());
            }
        }
    }

    private static String resolveTogglePropKey(String key) {
        if (key == null) return null;
        return switch (key.toLowerCase(java.util.Locale.ROOT)) {
            case "stealth" -> "stealth_mode";
            case "antiesp" -> "anti_esp.enabled";
            case "maps", "treasuremaps" -> "treasure_map_protection.enabled";
            case "enchant", "enchantment" -> "enchantment_rng.enabled";
            case "sounds" -> "coordinate_protection.spoof_global_sounds";
            case "thunder" -> "coordinate_protection.spoof_distant_thunder";
            case "database", "db" -> "database.enabled";
            default -> null;
        };
    }

    public static java.util.List<String> toggleKeys() {
        return java.util.List.of("stealth", "antiesp", "maps", "enchant", "sounds", "thunder", "database");
    }

    public synchronized Boolean getToggle(String key) {
        String propKey = resolveTogglePropKey(key);
        if (propKey == null) return null;
        return Boolean.parseBoolean(props.getProperty(propKey, "false").trim());
    }

    public synchronized boolean setToggle(String key, boolean value, Logger logger) {
        String propKey = resolveTogglePropKey(key);
        if (propKey == null) return false;
        props.setProperty(propKey, Boolean.toString(value));
        save(logger);
        return true;
    }

    private void applyDefaults() {
        props.setProperty("stealth_mode", "true");
        props.setProperty("seed_spoofing.intercept_login", "true");
        props.setProperty("seed_spoofing.intercept_respawn", "true");
        props.setProperty("seed_spoofing.rotate_on_respawn", "false");
        props.setProperty("coordinate_protection.spoof_global_sounds", "true");
        props.setProperty("coordinate_protection.spoof_distant_thunder", "true");
        props.setProperty("coordinate_protection.thunder_max_unspoofed_distance", "128");
        props.setProperty("anti_esp.enabled", "true");
        props.setProperty("anti_esp.obfuscate_equipment", "true");
        props.setProperty("anti_esp.scrub_dropped_items", "true");
        props.setProperty("anti_esp.strip_block_entity_loot_seed", "true");
        props.setProperty("anti_esp.mask_other_player_attributes", "true");
        props.setProperty("anti_esp.mask_other_player_health", "true");
        props.setProperty("anti_esp.quantized_health", "true");
        props.setProperty("anti_esp.scrub_potion_effects", "true");
        props.setProperty("anti_esp.scrub_absorption_and_air", "true");
        props.setProperty("anti_esp.sanitize_equipment_count", "true");
        props.setProperty("anti_esp.preserve_elytra_damage", "true");
        props.setProperty("anti_esp.strip_custom_data", "false");
        props.setProperty("enchantment_rng.enabled", "true");
        props.setProperty("enchantment_rng.mask_window_property", "true");
        props.setProperty("treasure_map_protection.enabled", "false");
        props.setProperty("treasure_map_protection.scrub_item_components", "true");
        props.setProperty("treasure_map_protection.scrub_merchant_offers", "true");
        props.setProperty("treasure_map_protection.scrub_entity_metadata", "true");
        props.setProperty("treasure_map_protection.scrub_map_pixels", "false");
        props.setProperty("database.enabled", "false");
        props.setProperty("database.log_events", "true");
    }

    private boolean bool(String key, boolean def) {
        String val = props.getProperty(key);
        return val == null ? def : Boolean.parseBoolean(val.trim());
    }

    private int integer(String key, int def, int min, int max) {
        String val = props.getProperty(key);
        if (val == null) return def;
        try {
            return Math.max(min, Math.min(max, Integer.parseInt(val.trim())));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    @Override public boolean isStealthMode() { return bool("stealth_mode", true); }
    @Override public boolean isInterceptLogin() { return bool("seed_spoofing.intercept_login", true); }
    @Override public boolean isInterceptRespawn() { return bool("seed_spoofing.intercept_respawn", true); }
    @Override public boolean isRotateOnRespawn() { return bool("seed_spoofing.rotate_on_respawn", false); }
    @Override public boolean isSpoofGlobalSounds() { return bool("coordinate_protection.spoof_global_sounds", true); }
    @Override public boolean isSpoofDistantThunder() { return bool("coordinate_protection.spoof_distant_thunder", true); }
    @Override public int getThunderMaxUnspoofedDistance() { return integer("coordinate_protection.thunder_max_unspoofed_distance", 128, 16, 4096); }
    @Override public boolean isAntiEspEnabled() { return bool("anti_esp.enabled", true); }
    @Override public boolean isAntiEspObfuscateEquipment() { return bool("anti_esp.obfuscate_equipment", true); }
    @Override public boolean isAntiEspScrubDroppedItems() { return bool("anti_esp.scrub_dropped_items", true); }
    @Override public boolean isAntiEspStripBlockEntityLootSeed() { return bool("anti_esp.strip_block_entity_loot_seed", true); }
    @Override public boolean isAntiEspMaskOtherPlayerAttributes() { return bool("anti_esp.mask_other_player_attributes", true); }
    @Override public boolean isAntiEspMaskOtherPlayerHealth() { return bool("anti_esp.mask_other_player_health", true); }
    @Override public boolean isAntiEspQuantizedHealth() { return bool("anti_esp.quantized_health", true); }
    @Override public boolean isAntiEspScrubPotionEffects() { return bool("anti_esp.scrub_potion_effects", true); }
    @Override public boolean isAntiEspScrubAbsorptionAndAir() { return bool("anti_esp.scrub_absorption_and_air", true); }
    @Override public boolean isAntiEspSanitizeEquipmentCount() { return bool("anti_esp.sanitize_equipment_count", true); }
    @Override public boolean isAntiEspPreserveElytraDamage() { return bool("anti_esp.preserve_elytra_damage", true); }
    @Override public boolean isAntiEspStripCustomData() { return bool("anti_esp.strip_custom_data", false); }
    @Override public boolean isEnchantmentRngEnabled() { return bool("enchantment_rng.enabled", true); }
    @Override public boolean isMaskEnchantWindowProperty() { return bool("enchantment_rng.mask_window_property", true); }
    @Override public boolean isTreasureMapProtectionEnabled() { return bool("treasure_map_protection.enabled", false); }
    @Override public boolean isTreasureMapScrubItemComponents() { return bool("treasure_map_protection.scrub_item_components", true); }
    @Override public boolean isTreasureMapScrubMerchantOffers() { return bool("treasure_map_protection.scrub_merchant_offers", true); }
    @Override public boolean isTreasureMapScrubEntityMetadata() { return bool("treasure_map_protection.scrub_entity_metadata", true); }
    @Override public boolean isTreasureMapScrubMapPixels() { return bool("treasure_map_protection.scrub_map_pixels", false); }
    @Override public boolean isDatabaseEnabled() { return bool("database.enabled", false); }
    @Override public boolean isDatabaseLogEvents() { return bool("database.log_events", true); }
}
