package me.sunsetrqsv.antiseedcracker.audit;

import me.sunsetrqsv.antiseedcracker.util.McVersionUtil;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Read-only worldgen and ESP configuration auditor across Paper 26.1-26.4.1:
 * inspects {@code spigot.yml}, {@code config/paper-world-defaults.yml},
 * {@code config/paper-global.yml} (item obfuscation, oversized-item-component sanitizer bypasses,
 * and {@code lodestone_tracker} compass-coordinate exposure), per-dimension {@code paper-world.yml}
 * files, {@code server.properties} ({@code level-seed} entropy), and world datapacks for
 * bedrock {@code worldgen/material_rule} (26.3+) / {@code worldgen/noise_settings} (<=26.2) overrides.
 */
public final class WorldConfigAuditor {

    private static final long VANILLA_SLIME_CHUNK_SEED = 987234911L;
    private static final long MIN_STRONG_NUMERIC_SEED  = 1_000_000_000L;
    private static final int  MAX_DATAPACK_SCAN_ITEMS  = 256;

    private static final Map<String, Object> VANILLA_SPIGOT_SALTS    = buildVanillaSpigotSalts();
    private static final Map<String, Object> VANILLA_PAPER_264_SALTS = buildVanillaPaper264Salts();
    private static final List<String>        PAPER_264_STRUCTURE_SETS = List.copyOf(VANILLA_PAPER_264_SALTS.keySet());

    private static Map<String, Object> buildVanillaPaper264Salts() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("minecraft:villages",          10387312);
        m.put("minecraft:desert_pyramids",   14357617);
        m.put("minecraft:igloos",            14357618);
        m.put("minecraft:jungle_temples",    14357619);
        m.put("minecraft:swamp_huts",        14357620);
        m.put("minecraft:ocean_monuments",   10387313);
        m.put("minecraft:shipwrecks",        165745295);
        m.put("minecraft:ocean_ruins",       14357621);
        m.put("minecraft:pillager_outposts", 165745296);
        m.put("minecraft:end_cities",        10387313);
        m.put("minecraft:nether_complexes",  30084232);
        m.put("minecraft:woodland_mansions", 10387319);
        m.put("minecraft:nether_fossils",    14357921);
        m.put("minecraft:ruined_portals",    34222645);
        m.put("minecraft:ancient_cities",    20083232);
        m.put("minecraft:trail_ruins",       83469867);
        m.put("minecraft:trial_chambers",    94251327);
        m.put("minecraft:abandoned_camp",    91231127);
        m.put("minecraft:buried_treasures",  10387320);
        m.put("minecraft:mineshafts",        "default");
        m.put("minecraft:strongholds",       "default");
        return Collections.unmodifiableMap(m);
    }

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
            boolean paperLodestoneUnobfuscated,
            boolean bedrockDatapackDetected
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
                    && !paperDualRandomBugRisk && !weakStringLevelSeed && !exposedPaperSlimeSeed
                    && !paperSanitizerBypassRisk && !paperLodestoneUnobfuscated) {
                return "A+";
            }
            if (structOk && paperFeatureSeedsRandom && !paperDualRandomBugRisk) {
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
        return auditServerRoot(serverRoot, null);
    }

    public static AuditReport auditServerRoot(File serverRoot, String mcVersion) {
        boolean requireAbandonedCamp = mcVersion == null || mcVersion.isBlank()
                || McVersionUtil.hasAbandonedCamp(mcVersion);
        boolean checkPaper264DualBug = mcVersion == null || mcVersion.isBlank()
                || McVersionUtil.hasMergedPaperConfig(mcVersion);
        File spigotFile = new File(serverRoot, "spigot.yml");
        File configDir = new File(serverRoot, "config");
        File paperDefaultsFile = new File(configDir, "paper-world-defaults.yml");
        File paperGlobalFile = new File(configDir, "paper-global.yml");
        File serverPropsFile = new File(serverRoot, "server.properties");

        boolean spigotFound = spigotFile.isFile();
        List<String> exposedSalts = new ArrayList<>();
        int totalSalts = requireAbandonedCamp ? VANILLA_SPIGOT_SALTS.size() : VANILLA_SPIGOT_SALTS.size() - 1;
        int randomizedSalts = 0;

        if (spigotFound) {
            YamlConfiguration spigot = YamlConfiguration.loadConfiguration(spigotFile);
            ConfigurationSection defaultWorld = spigot.getConfigurationSection("world-settings.default");
            for (Map.Entry<String, Object> entry : VANILLA_SPIGOT_SALTS.entrySet()) {
                String key = entry.getKey();
                if (!requireAbandonedCamp && "seed-abandonedcamp".equals(key)) continue;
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
            boolean manualSetsHardened = false;
            if (manualSets != null) {
                int hardenedCount = 0;
                int expectedSets = 0;
                for (Map.Entry<String, Object> entry : VANILLA_PAPER_264_SALTS.entrySet()) {
                    if (!requireAbandonedCamp && "minecraft:abandoned_camp".equals(entry.getKey())) continue;
                    expectedSets++;
                    if (manualSets.contains(entry.getKey())
                            && !isVanillaDefault(manualSets.get(entry.getKey()), entry.getValue())) {
                        hardenedCount++;
                    }
                }
                manualSetsHardened = expectedSets > 0 && hardenedCount == expectedSets;
            }
            paperStructureSeedsRandom = paperStructureSeedsAutoFlag || manualSetsHardened;

            paperFeatureSeedsRandom   = paper.getBoolean("feature-seeds.generate-random-seeds-for-all", false);
            paperAntiXrayEnabled      = paper.getBoolean("anticheat.anti-xray.enabled", false);
            paperAntiXrayEngineMode   = paper.getInt("anticheat.anti-xray.engine-mode", 1);

            boolean allChunksSlime = paper.getBoolean("entities.spawning.all-chunks-are-slime-chunks", false);
            if (!allChunksSlime) {
                if (paper.contains("entities.spawning.slime-chunk-seed")) {
                    long slimeSeed = paper.getLong("entities.spawning.slime-chunk-seed", VANILLA_SLIME_CHUNK_SEED);
                    exposedPaperSlimeSeed = (slimeSeed == VANILLA_SLIME_CHUNK_SEED);
                } else if (!spigotFound) {
                    // Paper 26.4+ removed spigot.yml; omitting slime-chunk-seed leaves vanilla 987234911 active.
                    exposedPaperSlimeSeed = true;
                }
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
                if (entry != null && entry.toLowerCase(Locale.ROOT).contains("lodestone_tracker")) {
                    paperLodestoneUnobfuscated = true;
                    break;
                }
            }
        }

        Properties serverProps = readServerProperties(serverPropsFile);
        String levelName = serverProps.getProperty("level-name", "world").trim();
        if (levelName.isEmpty()) levelName = "world";
        boolean weakSeed = isWeakLevelSeed(serverProps.getProperty("level-seed"));

        File worldsBaseDir = resolveWorldContainer(serverRoot);
        int featureSeedsInWorldCount = countGeneratedFeatureSeeds(worldsBaseDir, levelName);
        boolean dualBugRisk = checkPaper264DualBug
                && paperStructureSeedsAutoFlag
                && paperFeatureSeedsRandom
                && featureSeedsInWorldCount == 0;
        boolean bedrockDatapack = detectBedrockOverrideDatapack(worldsBaseDir, levelName);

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
                paperLodestoneUnobfuscated,
                bedrockDatapack
        );
    }

    /**
     * Inspects {@code <level-name>/datapacks/} (both unpacked folders and {@code .zip} archives)
     * for bedrock surface-rule overrides under {@code data/minecraft/worldgen/material_rule/}
     * (MC 26.3+) or {@code data/minecraft/worldgen/noise_settings/} (MC <=26.2).
     * Paper's {@code structure-seeds} and {@code feature-seeds} do NOT randomize bedrock patterns.
     */
    static boolean detectBedrockOverrideDatapack(File serverRoot, String levelName) {
        File datapacksDir = new File(new File(serverRoot, levelName), "datapacks");
        if (!datapacksDir.isDirectory()) return false;

        File[] entries = datapacksDir.listFiles();
        if (entries == null) return false;

        int scanned = 0;
        for (File entry : entries) {
            if (++scanned > MAX_DATAPACK_SCAN_ITEMS) break;
            if (entry.isDirectory()) {
                if (directoryContainsBedrockRule(entry.toPath())) return true;
            } else if (entry.isFile() && entry.getName().toLowerCase(Locale.ROOT).endsWith(".zip")) {
                if (zipContainsBedrockRule(entry)) return true;
            }
        }
        return false;
    }

    private static boolean directoryContainsBedrockRule(Path datapackDir) {
        Path dataDir = datapackDir.resolve("data");
        if (!Files.isDirectory(dataDir)) return false;
        // Walk data/<namespace>/worldgen/ directly so large datapacks with >256 recipes/advancements never truncate worldgen rules.
        try (Stream<Path> namespaces = Files.list(dataDir)) {
            for (Path nsDir : namespaces.limit(64).toList()) {
                if (!Files.isDirectory(nsDir)) continue;
                Path worldgenDir = nsDir.resolve("worldgen");
                if (!Files.isDirectory(worldgenDir)) continue;
                try (Stream<Path> walk = Files.walk(worldgenDir, 5)) {
                    boolean found = walk.limit(MAX_DATAPACK_SCAN_ITEMS * 4L)
                            .filter(Files::isRegularFile)
                            .map(p -> datapackDir.relativize(p).toString().replace('\\', '/'))
                            .anyMatch(WorldConfigAuditor::isBedrockWorldgenRulePath);
                    if (found) return true;
                } catch (IOException ignored) { }
            }
        } catch (IOException ignored) {
            return false;
        }
        return false;
    }

    private static boolean zipContainsBedrockRule(File zipFile) {
        try (ZipFile zf = new ZipFile(zipFile)) {
            Enumeration<? extends ZipEntry> entries = zf.entries();
            int count = 0;
            while (entries.hasMoreElements() && ++count <= MAX_DATAPACK_SCAN_ITEMS * 16) {
                ZipEntry ze = entries.nextElement();
                if (!ze.isDirectory() && isBedrockWorldgenRulePath(ze.getName().replace('\\', '/'))) {
                    return true;
                }
            }
        } catch (IOException ignored) {
            return false;
        }
        return false;
    }

    static boolean isBedrockWorldgenRulePath(String normalizedPath) {
        if (normalizedPath == null) return false;
        String p = normalizedPath.toLowerCase(Locale.ROOT);
        if (!p.startsWith("data/") || !p.endsWith(".json")) return false;
        return p.contains("/worldgen/material_rule/") || p.contains("/worldgen/noise_settings/");
    }

    /**
     * Inspects Paper 26.1+ per-dimension {@code paper-world.yml} files
     * ({@code <level-name>/dimensions/minecraft/overworld/paper-world.yml}, plus legacy
     * {@code <level-name>/paper-world.yml}) and returns the number of keys under
     * {@code feature-seeds.features}. A value {@code > 0} deterministically proves that
     * Paper #14587 did not skip feature-seed generation.
     */
    static File resolveWorldContainer(File serverRoot) {
        File bukkitFile = new File(serverRoot, "bukkit.yml");
        if (bukkitFile.isFile()) {
            YamlConfiguration bukkit = YamlConfiguration.loadConfiguration(bukkitFile);
            String container = bukkit.getString("settings.world-container", ".");
            if (container != null && !container.isBlank() && !container.trim().equals(".")) {
                File f = new File(container.trim());
                return f.isAbsolute() ? f : new File(serverRoot, container.trim());
            }
        }
        return serverRoot;
    }

    static int countGeneratedFeatureSeeds(File worldsBaseDir, String levelName) {
        File worldDir = new File(worldsBaseDir, levelName);
        List<File> candidates = new ArrayList<>();
        // MC 26.1+ layout: <level-name>/dimensions/<namespace>/<dimension>/paper-world.yml
        File dimsDir = new File(worldDir, "dimensions");
        if (dimsDir.isDirectory()) {
            File[] namespaces = dimsDir.listFiles(File::isDirectory);
            if (namespaces != null) {
                for (File ns : namespaces) {
                    File[] dims = ns.listFiles(File::isDirectory);
                    if (dims != null) {
                        for (File dim : dims) {
                            candidates.add(new File(dim, "paper-world.yml"));
                        }
                    }
                }
            }
        }
        // MC 1.21.x legacy Bukkit/Paper layout: <level-name>{,_nether,_the_end}/paper-world.yml
        candidates.add(new File(worldDir, "paper-world.yml"));
        candidates.add(new File(worldsBaseDir, levelName + "_nether/paper-world.yml"));
        candidates.add(new File(worldsBaseDir, levelName + "_the_end/paper-world.yml"));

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
    public static boolean isWeakLevelSeed(String levelSeed) {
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
