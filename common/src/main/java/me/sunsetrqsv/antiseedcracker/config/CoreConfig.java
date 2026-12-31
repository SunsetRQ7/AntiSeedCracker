package me.sunsetrqsv.antiseedcracker.config;

/**
 * Platform-agnostic configuration contract consumed by {@code :common} packet interceptors
 * and core services across Bukkit/Paper/Folia, Fabric, and Sponge.
 */
public interface CoreConfig {

    boolean isStealthMode();

    boolean isInterceptLogin();
    boolean isInterceptRespawn();
    boolean isRotateOnRespawn();

    boolean isSpoofGlobalSounds();
    boolean isSpoofDistantThunder();
    int getThunderMaxUnspoofedDistance();

    boolean isAntiEspEnabled();
    boolean isAntiEspObfuscateEquipment();
    boolean isAntiEspScrubDroppedItems();
    boolean isAntiEspStripBlockEntityLootSeed();
    boolean isAntiEspMaskOtherPlayerAttributes();
    boolean isAntiEspMaskOtherPlayerHealth();
    boolean isAntiEspQuantizedHealth();
    boolean isAntiEspScrubPotionEffects();
    boolean isAntiEspScrubAbsorptionAndAir();
    boolean isAntiEspSanitizeEquipmentCount();
    boolean isAntiEspPreserveElytraDamage();
    boolean isAntiEspStripCustomData();

    boolean isEnchantmentRngEnabled();
    boolean isMaskEnchantWindowProperty();

    boolean isTreasureMapProtectionEnabled();
    boolean isTreasureMapScrubItemComponents();
    boolean isTreasureMapScrubMerchantOffers();
    boolean isTreasureMapScrubEntityMetadata();
    boolean isTreasureMapScrubMapPixels();

    boolean isDatabaseEnabled();
    boolean isDatabaseLogEvents();
}
