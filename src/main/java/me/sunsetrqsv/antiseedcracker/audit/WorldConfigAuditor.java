package me.sunsetrqsv.antiseedcracker.audit;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * Read-only worldgen and ESP configuration auditor across Paper 26.1-26.4.1:
 * inspects {@code spigot.yml}, {@code config/paper-world-defaults.yml},
 * {@code config/paper-global.yml} (item obfuscation, oversized-item-component sanitizer bypasses,
 * and {@code lodestone_tracker} compass-coordinate exposure), per-dimension {@code paper-world.yml}
 * files, and {@code server.properties} ({@code level-seed} entropy).
 */
public final class WorldConfigAuditor {

    private static final long VANILLA_SLIME_CHUNK_SEED = 987234911L;
    private static final long MIN_STRONG_NUMERIC_SEED  = 1_000_000_000L;

    private static final Map<String, Object> VANILLA_SPIGOT_SALTS     = buildVanillaSpigotSalts();
    private static final List<String>        PAPER_264_STRUCTURE_SETS = List.of(
            "minecraft:villages",
            "minecraft:desert_pyramids",
            "minecraft:igloos",
            "minecraft:jungle_temples",
            "minecraft:swamp_huts",
            "minecraft:ocean_monuments",
            "minecraft:shipwrecks",
            "minecraft:ocean_ruins",
            "minecraft:pillager_outposts",
            "minecraft:end_cities",
            "minecraft:nether_complexes",
            "minecraft:woodland_mansions",
            "minecraft:nether_fossils",
            "minecraft:ruined_portals",
            "minecraft:ancient_cities",
            "minecraft:trail_ruins",
            "minecraft:trial_chambers",
            "minecraft:abandoned_camp",
            "minecraft:buried_treasures",
            "minecraft:mineshafts",
            "minecraft:strongholds"
    );

    private static Map<String, Object> buildVanillaSpigotSalts() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("seed-village",        10387312);
        m.put("seed-desert",         14357617);
        m.put("seed-igloo",          14357618);
        m.put("seed-jungle",         14357619);
        m.put("seed-swamp",          14357620);
        m.put("seed-monument",       10387313);
        m.put("seed-shipwreck",      165745295);
        m.put("seed-ocean",          14357621);
        m.put("seed-outpost",        165745296);
        m.put("seed-endcity",        10387313);
        m.put("seed-slime",          987234911);
        m.put("seed-nether",         30084232);
        m.put("seed-mansion",        10387319);
        m.put("seed-fossil",         14357921);
        m.put("seed-portal",         34222645);
        m.put("seed-ancientcity",    20083232);
        m.put("seed-trailruins",     83469867);
        m.put("seed-trialchambers",  94251327);
        m.put("seed-abandonedcamp",  91231127);
        m.put("seed-buriedtreasure", 10387320);
        m.put("seed-mineshaft",      "default");
        m.put("seed-stronghold",     "default");
        return Collections.unmodifiableMap(m);
    }

    private WorldConfigAuditor() {}

    public record AuditReport(
            boolean spigotFound,
            int totalSpigotSalts,
            int randomizedSpigotSalts,
            List<String> exposedSpigotSalts,
            boolean paperDefaultsFound,
            boolean paperStructureSeedsRandom,
            boolean paperFeatureSeedsRandom,
            boolean paperAntiXrayEnabled,
            int paperAntiXrayEngineMode,
            boolean paperDualRandomBugRisk,
            boolean weakStringLevelSeed,
            boolean exposedPaperSlimeSeed,
            int featureSeedsInWorldCount,
            boolean paperItemObfuscationEnabled,
            boolean paperSanitizerBypassRisk,
            boolean paperLodestoneUnobfuscated
    ) {
        public boolean structuresHardened() {
            return paperStructureSeedsRandom
                    || (spigotFound && exposedSpigotSalts.isEmpty());
        }

        public boolean featureSeedsVerifiedInWorld() {
            return featureSeedsInWorldCount > 0;
        }

        public String grade() {
            if (!spigotFound && !paperDefaultsFound) return "UNKNOWN";
            boolean structOk = structuresHardened();
            if (structOk && paperFeatureSeedsRandom && paperAntiXrayEnabled
                    && !paperDualRandomBugRisk && !weakStringLevelSeed && !exposedPaperSlimeSeed) {
                return "A+";
            }
            if (structOk && paperFeatureSeedsRandom) {
                return "A";
            }
            if (structOk || randomizedSpigotSalts >= (totalSpigotSalts * 3 / 4) || paperFeatureSeedsRandom) {
                return "B";
            }
            if (randomizedSpigotSalts > 0 || paperAntiXrayEnabled) {
                return "C";
            }
            return "D";
        }
    }

    public static AuditReport auditServerRoot(File serverRoot) {
        File spigotFile = new File(serverRoot, "spigot.yml");
        File configDir = new File(serverRoot, "config");
        File paperDefaultsFile = new File(configDir, "paper-world-defaults.yml");
        File paperGlobalFile = new File(configDir, "paper-global.yml");
        File serverPropsFile = new File(serverRoot, "server.properties");

        boolean spigotFound = spigotFile.isFile();
        List<String> exposedSalts = new ArrayList<>();
        int totalSalts = VANILLA_SPIGOT_SALTS.size();
        int randomizedSalts = 0;

        if (spigotFound) {
            YamlConfiguration spigot = YamlConfiguration.loadConfiguration(spigotFile);
            ConfigurationSection defaultWorld = spigot.getConfigurationSection("world-settings.default");
            for (Map.Entry<String, Object> entry : VANILLA_SPIGOT_SALTS.entrySet()) {
                String key = entry.getKey();
                Object vanilla = entry.getValue();
                if (defaultWorld == null || !defaultWorld.contains(key)) {
                    exposedSalts.add(key);
                    continue;
                }
                if (isVanillaDefault(defaultWorld.get(key), vanilla)) {
                    exposedSalts.add(key);
                } else {
                    randomizedSalts++;
                }
            }
        }

        boolean paperDefaultsFound = paperDefaultsFile.isFile();
        boolean paperStructureSeedsRandom = false;
        boolean paperStructureSeedsAutoFlag = false;
        boolean paperFeatureSeedsRandom = false;
        boolean paperAntiXrayEnabled = false;
        int paperAntiXrayEngineMode = 1;
        boolean exposedPaperSlimeSeed = false;

        if (paperDefaultsFound) {
            YamlConfiguration paper = YamlConfiguration.loadConfiguration(paperDefaultsFile);
            paperStructureSeedsAutoFlag = paper.getBoolean("structure-seeds.generate-random-seeds-for-all", false);
            ConfigurationSection manualSets = paper.getConfigurationSection("structure-seeds.structure-sets");
            boolean manualSetsHardened = manualSets != null && manualSets.getKeys(false).size() >= 18;
            paperStructureSeedsRandom = paperStructureSeedsAutoFlag || manualSetsHardened;

            paperFeatureSeedsRandom   = paper.getBoolean("feature-seeds.generate-random-seeds-for-all", false);
            paperAntiXrayEnabled      = paper.getBoolean("anticheat.anti-xray.enabled", false);
            paperAntiXrayEngineMode   = paper.getInt("anticheat.anti-xray.engine-mode", 1);

            if (paper.contains("entities.spawning.slime-chunk-seed")) {
                long slimeSeed = paper.getLong("entities.spawning.slime-chunk-seed", VANILLA_SLIME_CHUNK_SEED);
                exposedPaperSlimeSeed = (slimeSeed == VANILLA_SLIME_CHUNK_SEED);
            }
        }

        boolean paperItemObfuscationEnabled = false;
        boolean paperSanitizerBypassRisk = false;
        boolean paperLodestoneUnobfuscated = false;
        if (paperGlobalFile.isFile()) {
            YamlConfiguration global = YamlConfiguration.loadConfiguration(paperGlobalFile);
            paperItemObfuscationEnabled = global.getBoolean(
                    "anticheat.obfuscation.items.enable-item-obfuscation", false);
            List<String> dontSanitize = global.getStringList(
                    "unsupported-settings.oversized-item-component-sanitizer.dont-sanitize");
            paperSanitizerBypassRisk = !dontSanitize.isEmpty();
            List<String> dontObfuscate = global.getStringList(
                    "anticheat.obfuscation.items.all-models.dont-obfuscate");
            for (String entry : dontObfuscate) {
                if (entry != null && entry.toLowerCase(java.util.Locale.ROOT).contains("lodestone_tracker")) {
                    paperLodestoneUnobfuscated = true;
                    break;
                }
            }
        }

        Properties serverProps = readServerProperties(serverPropsFile);
        String levelName = serverProps.getProperty("level-name", "world").trim();
        if (levelName.isEmpty()) levelName = "world";
        boolean weakSeed = isWeakLevelSeed(serverProps.getProperty("level-seed"));

        int featureSeedsInWorldCount = countGeneratedFeatureSeeds(serverRoot, levelName);
        boolean dualBugRisk = paperStructureSeedsAutoFlag
                && paperFeatureSeedsRandom
                && featureSeedsInWorldCount == 0;

        return new AuditReport(
                spigotFound,
                totalSalts,
                randomizedSalts,
                Collections.unmodifiableList(exposedSalts),
                paperDefaultsFound,
                paperStructureSeedsRandom,
                paperFeatureSeedsRandom,
                paperAntiXrayEnabled,
                paperAntiXrayEngineMode,
                dualBugRisk,
                weakSeed,
                exposedPaperSlimeSeed,
                featureSeedsInWorldCount,
                paperItemObfuscationEnabled,
                paperSanitizerBypassRisk,
                paperLodestoneUnobfuscated
        );
    }

    /**
     * Inspects Paper 26.1+ per-dimension {@code paper-world.yml} files
     * ({@code <level-name>/dimensions/minecraft/overworld/paper-world.yml}, plus legacy
     * {@code <level-name>/paper-world.yml}) and returns the number of keys under
     * {@code feature-seeds.features}. A value {@code > 0} deterministically proves that
     * Paper #14587 did not skip feature-seed generation.
     */
    static int countGeneratedFeatureSeeds(File serverRoot, String levelName) {
        File worldDir = new File(serverRoot, levelName);
        File[] candidates = new File[] {
                new File(worldDir, "dimensions/minecraft/overworld/paper-world.yml"),
                new File(worldDir, "dimensions/minecraft/the_nether/paper-world.yml"),
                new File(worldDir, "dimensions/minecraft/the_end/paper-world.yml"),
                new File(worldDir, "paper-world.yml")
        };
        int maxFound = 0;
        for (File candidate : candidates) {
            if (!candidate.isFile()) continue;
            YamlConfiguration cfg = YamlConfiguration.loadConfiguration(candidate);
            ConfigurationSection section = cfg.getConfigurationSection("feature-seeds.features");
            if (section != null) {
                maxFound = Math.max(maxFound, section.getKeys(false).size());
            }
        }
        return maxFound;
    }

    /** Generates 22 cryptographically random structure salts formatted for legacy spigot.yml (Paper 26.1-26.3). */
    public static List<String> generateRandomSpigotSalts() {
        SecureRandom rng = new SecureRandom();
        List<String> lines = new ArrayList<>(VANILLA_SPIGOT_SALTS.size());
        for (String key : VANILLA_SPIGOT_SALTS.keySet()) {
            if (key.equals("seed-stronghold") || key.equals("seed-slime")) {
                long val = rng.nextLong();
                lines.add("    " + key + ": " + val);
            } else {
                int val = 100_000_000 + rng.nextInt(1_900_000_000);
                lines.add("    " + key + ": " + val);
            }
        }
        return lines;
    }

    /**
     * Generates cryptographically random structure-sets and slime-chunk-seed YAML formatted for
     * Paper 26.4+ ({@code config/paper-world-defaults.yml} or
     * {@code world/dimensions/<ns>/<dim>/paper-world.yml}), respecting 32-bit int vs 64-bit long
     * ({@code minecraft:strongholds} and {@code slime-chunk-seed}).
     */
    public static List<String> generateRandomPaper264Salts() {
        SecureRandom rng = new SecureRandom();
        List<String> lines = new ArrayList<>(PAPER_264_STRUCTURE_SETS.size() + 6);
        lines.add("structure-seeds:");
        lines.add("  generate-random-seeds-for-all: false");
        lines.add("  structure-sets:");
        for (String setId : PAPER_264_STRUCTURE_SETS) {
            if (setId.equals("minecraft:strongholds")) {
                lines.add("    " + setId + ": " + rng.nextLong());
            } else {
                int val = 100_000_000 + rng.nextInt(1_900_000_000);
                lines.add("    " + setId + ": " + val);
            }
        }
        lines.add("entities:");
        lines.add("  spawning:");
        lines.add("    slime-chunk-seed: " + rng.nextLong());
        return lines;
    }

    /**
     * Flags low-entropy {@code level-seed} values: non-numeric strings (collapsed from 64-bit to
     * 32-bit via {@link String#hashCode()}) and trivial short numeric seeds ({@code |n| < 1e9}).
     */
    static boolean isWeakLevelSeed(String levelSeed) {
        if (levelSeed == null) return false;
        String trimmed = levelSeed.trim();
        if (trimmed.isEmpty()) return false;
        try {
            long parsed = Long.parseLong(trimmed);
            return parsed != Long.MIN_VALUE && Math.abs(parsed) < MIN_STRONG_NUMERIC_SEED;
        } catch (NumberFormatException e) {
            return true;
        }
    }

    private static Properties readServerProperties(File serverPropsFile) {
        Properties props = new Properties();
        if (!serverPropsFile.isFile()) return props;
        try (FileInputStream in = new FileInputStream(serverPropsFile)) {
            props.load(in);
        } catch (IOException ignored) { }
        return props;
    }

    static boolean isVanillaDefault(Object configured, Object vanilla) {
        if (configured == null) return true;
        if (vanilla instanceof String s) {
            return configured.toString().trim().equalsIgnoreCase(s);
        }
        if (configured instanceof Number num && vanilla instanceof Number vNum) {
            return num.longValue() == vNum.longValue();
        }
        return configured.toString().trim().equals(vanilla.toString());
    }
}
