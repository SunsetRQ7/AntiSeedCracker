package me.sunsetrqsv.antiseedcracker.config;

import org.bukkit.configuration.file.FileConfiguration;

import java.util.List;
import java.util.Locale;

public final class PluginConfig implements CoreConfig {

    private static final List<String> DEFAULT_TRACKED_STRUCTURES = List.of(
            "shipwreck", "shipwreck_beached", "desert_pyramid", "jungle_pyramid",
            "swamp_hut", "pillager_outpost", "monument", "igloo", "buried_treasure",
            "end_city", "ancient_city", "trial_chambers", "abandoned_camp"
    );

    private final boolean stealthMode;
    private final boolean blockConsoleSeed;
    private final boolean blockRconSeed;

    private final boolean interceptLogin;
    private final boolean interceptRespawn;
    private final boolean rotateOnRespawn;

    private final boolean spoofGlobalSounds;
    private final boolean spoofDistantThunder;
    private final int     thunderMaxUnspoofedDistance;

    private final boolean antiEspEnabled;
    private final boolean antiEspObfuscateEquipment;
    private final boolean antiEspScrubDroppedItems;
    private final boolean antiEspStripBlockEntityLootSeed;
    private final boolean antiEspMaskOtherPlayerAttributes;
    private final boolean antiEspMaskOtherPlayerHealth;
    private final boolean antiEspQuantizedHealth;
    private final boolean antiEspScrubPotionEffects;
    private final boolean antiEspScrubAbsorptionAndAir;
    private final boolean antiEspSanitizeEquipmentCount;
    private final boolean antiEspPreserveElytraDamage;
    private final boolean antiEspStripCustomData;

    private final boolean enchantmentRngEnabled;
    private final boolean maskEnchantWindowProperty;
    private final boolean lootRngEnabled;

    private final boolean configAuditorEnabled;
    private final boolean configAuditorOnStartup;

    private final boolean      endSpikesEnabled;
    private final List<String> endSpikeWorlds;
    private final boolean      endSpikesModifyWorld;

    private final boolean      endCitiesEnabled;
    private final List<String> endCityWorlds;
    private final boolean      endCitiesModifyWorld;

    private final boolean spoofLocateEnabled;
    private final int     spoofLocateMaxOffset;

    private final boolean seedIntegrityMonitorEnabled;

    private final boolean      slimeChunkObfuscationEnabled;
    private final List<String> slimeChunkObfuscationWorlds;

    private final boolean      structureReconMonitorEnabled;
    private final int          structureReconThreshold;
    private final int          structureReconMinDistinctTypes;
    private final int          structureReconWindowSeconds;
    private final int          structureReconAlertCooldownSeconds;
    private final int          structureReconTeleportGraceSeconds;
    private final boolean      structureReconIgnoreCreativeAndSpectator;
    private final List<String> structureReconTrackedStructures;

    private final boolean      eyeOfEnderEnabled;
    private final List<String> eyeOfEnderWorlds;
    private final int          fakeStrongholdMinDist;
    private final int          fakeStrongholdMaxDist;

    private final boolean treasureMapProtectionEnabled;
    private final boolean treasureMapScrubItemComponents;
    private final boolean treasureMapScrubMerchantOffers;
    private final boolean treasureMapScrubEntityMetadata;
    private final boolean treasureMapScrubMapPixels;

    private final boolean updateCheckerEnabled;
    private final String  modrinthProjectId;

    private final boolean databaseEnabled;
    private final boolean databaseLogEvents;
    private final int     databaseMaxEventAgeDays;

    private final List<String> extraBlockedCommands;

    private final boolean commandProbingMonitorEnabled;
    private final int     commandProbingThreshold;
    private final int     commandProbingWindowSeconds;

    private final String messageSeedBlockedPlayer;
    private final String messageSeedBlockedConsole;

    public PluginConfig(FileConfiguration cfg) {
        this.stealthMode      = cfg.getBoolean("stealth_mode", true);
        this.blockConsoleSeed = cfg.getBoolean("command_protection.block_console_seed", false);
        this.blockRconSeed    = cfg.getBoolean("command_protection.block_rcon_seed", true);

        this.interceptLogin   = cfg.getBoolean("seed_obfuscation.intercept_login", true);
        this.interceptRespawn = cfg.getBoolean("seed_obfuscation.intercept_respawn", true);
        this.rotateOnRespawn  = cfg.getBoolean("seed_obfuscation.rotate_on_respawn", false);

        this.spoofGlobalSounds           = cfg.getBoolean("coordinate_protection.spoof_global_sounds", true);
        this.spoofDistantThunder         = cfg.getBoolean("coordinate_protection.spoof_distant_thunder", true);
        this.thunderMaxUnspoofedDistance = Math.max(16,
                cfg.getInt("coordinate_protection.thunder_max_unspoofed_distance", 128));

        this.antiEspEnabled                   = cfg.getBoolean("anti_esp.enabled", true);
        this.antiEspObfuscateEquipment        = cfg.getBoolean("anti_esp.obfuscate_equipment", true);
        this.antiEspScrubDroppedItems         = cfg.getBoolean("anti_esp.scrub_dropped_items", true);
        this.antiEspStripBlockEntityLootSeed  = cfg.getBoolean("anti_esp.strip_block_entity_loot_seed", true);
        this.antiEspMaskOtherPlayerAttributes = cfg.getBoolean("anti_esp.mask_other_player_attributes", true);
        this.antiEspMaskOtherPlayerHealth     = cfg.getBoolean("anti_esp.mask_other_player_health", true);
        String healthMode = cfg.getString("anti_esp.health_spoof_mode", "QUANTIZED");
        this.antiEspQuantizedHealth           = healthMode == null || !healthMode.trim().equalsIgnoreCase("FIXED_FULL");
        this.antiEspScrubPotionEffects        = cfg.getBoolean("anti_esp.scrub_potion_effects", true);
        this.antiEspScrubAbsorptionAndAir     = cfg.getBoolean("anti_esp.scrub_absorption_and_air", true);
        this.antiEspSanitizeEquipmentCount    = cfg.getBoolean("anti_esp.sanitize_equipment_count", true);
        this.antiEspPreserveElytraDamage      = cfg.getBoolean("anti_esp.preserve_elytra_damage", true);
        this.antiEspStripCustomData           = cfg.getBoolean("anti_esp.strip_custom_data", false);

        this.enchantmentRngEnabled     = cfg.getBoolean("enchantment_rng.enabled", true);
        this.maskEnchantWindowProperty = cfg.getBoolean("enchantment_rng.mask_window_property", true);
        this.lootRngEnabled            = cfg.getBoolean("loot_rng.enabled", true);

        this.configAuditorEnabled   = cfg.getBoolean("config_auditor.enabled", true);
        this.configAuditorOnStartup = cfg.getBoolean("config_auditor.run_on_startup", true);

        this.endSpikesEnabled     = cfg.getBoolean("structure_protection.end_spikes.enabled", false);
        this.endSpikeWorlds       = List.copyOf(cfg.getStringList("structure_protection.end_spikes.worlds"));
        this.endSpikesModifyWorld = cfg.getBoolean("structure_protection.end_spikes.modify_world", true);

        this.endCitiesEnabled     = cfg.getBoolean("structure_protection.end_cities.enabled", false);
        this.endCityWorlds        = List.copyOf(cfg.getStringList("structure_protection.end_cities.worlds"));
        this.endCitiesModifyWorld = cfg.getBoolean("structure_protection.end_cities.modify_world", true);

        this.spoofLocateEnabled   = cfg.getBoolean("structure_protection.spoof_locate_command.enabled", true);
        this.spoofLocateMaxOffset = Math.max(100,
                cfg.getInt("structure_protection.spoof_locate_command.max_offset", 2000));

        this.seedIntegrityMonitorEnabled = cfg.getBoolean("seed_integrity_monitor.enabled", true);

        this.slimeChunkObfuscationEnabled = cfg.getBoolean("slime_chunk_obfuscation.enabled", false);
        this.slimeChunkObfuscationWorlds  = List.copyOf(cfg.getStringList("slime_chunk_obfuscation.worlds"));

        this.structureReconMonitorEnabled             = cfg.getBoolean("structure_recon_monitor.enabled", true);
        this.structureReconThreshold                  = Math.max(2,
                cfg.getInt("structure_recon_monitor.threshold", 6));
        this.structureReconMinDistinctTypes           = Math.max(1,
                cfg.getInt("structure_recon_monitor.min_distinct_types", 2));
        this.structureReconWindowSeconds              = Math.max(30,
                cfg.getInt("structure_recon_monitor.window_seconds", 900));
        this.structureReconAlertCooldownSeconds       = Math.max(10,
                cfg.getInt("structure_recon_monitor.alert_cooldown_seconds", 300));
        this.structureReconTeleportGraceSeconds       = Math.max(0,
                cfg.getInt("structure_recon_monitor.teleport_grace_seconds", 5));
        this.structureReconIgnoreCreativeAndSpectator = cfg.getBoolean(
                "structure_recon_monitor.ignore_creative_and_spectator", true);
        List<String> configuredStructures = cfg.getStringList("structure_recon_monitor.tracked_structures");
        this.structureReconTrackedStructures = configuredStructures.isEmpty()
                ? DEFAULT_TRACKED_STRUCTURES
                : List.copyOf(configuredStructures);

        this.eyeOfEnderEnabled     = cfg.getBoolean("eye_of_ender_protection.enabled", false);
        this.eyeOfEnderWorlds      = List.copyOf(cfg.getStringList("eye_of_ender_protection.worlds"));
        this.fakeStrongholdMinDist = Math.max(100,
                cfg.getInt("eye_of_ender_protection.fake_stronghold_min_distance", 800));
        this.fakeStrongholdMaxDist = Math.max(this.fakeStrongholdMinDist + 100,
                cfg.getInt("eye_of_ender_protection.fake_stronghold_max_distance", 4000));

        this.treasureMapProtectionEnabled    = cfg.getBoolean("treasure_map_protection.enabled", false);
        this.treasureMapScrubItemComponents  = cfg.getBoolean("treasure_map_protection.scrub_item_components", true);
        this.treasureMapScrubMerchantOffers  = cfg.getBoolean("treasure_map_protection.scrub_merchant_offers", true);
        this.treasureMapScrubEntityMetadata  = cfg.getBoolean("treasure_map_protection.scrub_entity_metadata", true);
        this.treasureMapScrubMapPixels       = cfg.getBoolean("treasure_map_protection.scrub_map_pixels", false);

        this.updateCheckerEnabled = cfg.getBoolean("update_checker.enabled", true);
        this.modrinthProjectId    = cfg.getString("update_checker.modrinth_id", "gQUW81Bf");

        this.databaseEnabled         = cfg.getBoolean("database.enabled", true);
        this.databaseLogEvents       = cfg.getBoolean("database.log_events", true);
        this.databaseMaxEventAgeDays = Math.max(1, cfg.getInt("database.max_event_age_days", 30));

        this.extraBlockedCommands = cfg.getStringList("extra_blocked_commands").stream()
                .map(PluginConfig::normalizeExtraBlockedCommand)
                .filter(s -> !s.isEmpty())
                .toList();

        this.commandProbingMonitorEnabled = cfg.getBoolean("command_probing_monitor.enabled", true);
        this.commandProbingThreshold      = Math.max(2, cfg.getInt("command_probing_monitor.threshold", 5));
        this.commandProbingWindowSeconds  = Math.max(5, cfg.getInt("command_probing_monitor.window_seconds", 30));

        this.messageSeedBlockedPlayer = colorize(cfg.getString(
                "messages.seed_blocked_player",
                "&cUnknown or incomplete command, see below for error"));
        this.messageSeedBlockedConsole = colorize(cfg.getString(
                "messages.seed_blocked_console",
                "&c[AntiSeedCracker] Seed access is restricted."));
    }

    static String normalizeExtraBlockedCommand(String raw) {
        if (raw == null) return "";
        String cleaned = raw.trim().toLowerCase(Locale.ROOT);
        while (cleaned.startsWith("/")) {
            cleaned = cleaned.substring(1).trim();
        }
        return cleaned.replaceAll("\\s+", " ");
    }

    private static String colorize(String s) {
        return s == null ? "" : s.replace('&', '§');
    }

    public boolean isStealthMode()                     { return stealthMode; }
    public boolean isBlockConsoleSeed()                { return blockConsoleSeed; }
    public boolean isBlockRconSeed()                   { return blockRconSeed; }

    public boolean isInterceptLogin()                  { return interceptLogin; }
    public boolean isInterceptRespawn()                { return interceptRespawn; }
    public boolean isRotateOnRespawn()                 { return rotateOnRespawn; }

    public boolean isSpoofGlobalSounds()               { return spoofGlobalSounds; }
    public boolean isSpoofDistantThunder()             { return spoofDistantThunder; }
    public int     getThunderMaxUnspoofedDistance()    { return thunderMaxUnspoofedDistance; }

    public boolean isAntiEspEnabled()                  { return antiEspEnabled; }
    public boolean isAntiEspObfuscateEquipment()       { return antiEspObfuscateEquipment; }
    public boolean isAntiEspScrubDroppedItems()        { return antiEspScrubDroppedItems; }
    public boolean isAntiEspStripBlockEntityLootSeed() { return antiEspStripBlockEntityLootSeed; }
    public boolean isAntiEspMaskOtherPlayerAttributes(){ return antiEspMaskOtherPlayerAttributes; }
    public boolean isAntiEspMaskOtherPlayerHealth()    { return antiEspMaskOtherPlayerHealth; }
    public boolean isAntiEspStripCustomData()          { return antiEspStripCustomData; }
    public boolean isAntiEspQuantizedHealth()         { return antiEspQuantizedHealth; }
    public boolean isAntiEspScrubPotionEffects()      { return antiEspScrubPotionEffects; }
    public boolean isAntiEspScrubAbsorptionAndAir()   { return antiEspScrubAbsorptionAndAir; }
    public boolean isAntiEspSanitizeEquipmentCount()  { return antiEspSanitizeEquipmentCount; }
    public boolean isAntiEspPreserveElytraDamage()    { return antiEspPreserveElytraDamage; }

    public boolean isEnchantmentRngEnabled()           { return enchantmentRngEnabled; }
    public boolean isMaskEnchantWindowProperty()       { return maskEnchantWindowProperty; }
    public boolean isLootRngEnabled()                  { return lootRngEnabled; }

    public boolean isConfigAuditorEnabled()            { return configAuditorEnabled; }
    public boolean isConfigAuditorOnStartup()          { return configAuditorOnStartup; }

    public boolean      isEndSpikesEnabled()           { return endSpikesEnabled; }
    public List<String> getEndSpikeWorlds()            { return endSpikeWorlds; }
    public boolean      isEndSpikesModifyWorld()       { return endSpikesModifyWorld; }

    public boolean      isEndCitiesEnabled()           { return endCitiesEnabled; }
    public List<String> getEndCityWorlds()             { return endCityWorlds; }
    public boolean      isEndCitiesModifyWorld()       { return endCitiesModifyWorld; }

    public boolean isSpoofLocateEnabled()              { return spoofLocateEnabled; }
    public int     getSpoofLocateMaxOffset()           { return spoofLocateMaxOffset; }

    public boolean isSeedIntegrityMonitorEnabled()     { return seedIntegrityMonitorEnabled; }

    public boolean      isSlimeChunkObfuscationEnabled() { return slimeChunkObfuscationEnabled; }
    public List<String> getSlimeChunkObfuscationWorlds() { return slimeChunkObfuscationWorlds; }

    public boolean      isStructureReconMonitorEnabled()             { return structureReconMonitorEnabled; }
    public int          getStructureReconThreshold()                 { return structureReconThreshold; }
    public int          getStructureReconMinDistinctTypes()          { return structureReconMinDistinctTypes; }
    public int          getStructureReconWindowSeconds()             { return structureReconWindowSeconds; }
    public int          getStructureReconAlertCooldownSeconds()      { return structureReconAlertCooldownSeconds; }
    public int          getStructureReconTeleportGraceSeconds()      { return structureReconTeleportGraceSeconds; }
    public boolean      isStructureReconIgnoreCreativeAndSpectator() { return structureReconIgnoreCreativeAndSpectator; }
    public List<String> getStructureReconTrackedStructures()         { return structureReconTrackedStructures; }

    public boolean      isEyeOfEnderEnabled()          { return eyeOfEnderEnabled; }
    public List<String> getEyeOfEnderWorlds()          { return eyeOfEnderWorlds; }
    public int          getFakeStrongholdMinDist()     { return fakeStrongholdMinDist; }
    public int          getFakeStrongholdMaxDist()     { return fakeStrongholdMaxDist; }

    public boolean isTreasureMapProtectionEnabled()    { return treasureMapProtectionEnabled; }
    public boolean isTreasureMapScrubItemComponents()  { return treasureMapScrubItemComponents; }
    public boolean isTreasureMapScrubMerchantOffers()  { return treasureMapScrubMerchantOffers; }
    public boolean isTreasureMapScrubEntityMetadata()  { return treasureMapScrubEntityMetadata; }
    public boolean isTreasureMapScrubMapPixels()       { return treasureMapScrubMapPixels; }

    public boolean isUpdateCheckerEnabled()            { return updateCheckerEnabled; }
    public String  getModrinthProjectId()              { return modrinthProjectId; }

    public boolean isDatabaseEnabled()                 { return databaseEnabled; }
    public boolean isDatabaseLogEvents()               { return databaseLogEvents; }
    public int     getDatabaseMaxEventAgeDays()        { return databaseMaxEventAgeDays; }

    public List<String> getExtraBlockedCommands()      { return extraBlockedCommands; }

    public boolean isCommandProbingMonitorEnabled()    { return commandProbingMonitorEnabled; }
    public int     getCommandProbingThreshold()        { return commandProbingThreshold; }
    public int     getCommandProbingWindowSeconds()    { return commandProbingWindowSeconds; }

    public String getMessageSeedBlockedPlayer()        { return messageSeedBlockedPlayer; }
    public String getMessageSeedBlockedConsole()       { return messageSeedBlockedConsole; }
}
