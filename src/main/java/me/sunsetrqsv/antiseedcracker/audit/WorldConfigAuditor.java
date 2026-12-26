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
 * Read-only worldgen configuration auditor across Paper 26.1–26.4:
 * inspects {@code spigot.yml}, {@code config/paper-world-defaults.yml}, and
 * {@code server.properties} ({@code level-seed} entropy), and flags Paper 26.4 bug #14587
 * and Paper 26.2 trap #14236.
 */
public final class WorldConfigAuditor {

    private static final Map<String, Object> VANILLA_SPIGOT_SALTS = buildVanillaSalts();

    private static Map<String, Object> buildVanillaSalts() {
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
            boolean weakStringLevelSeed
    ) {
        public boolean structuresHardened() {
            return paperStructureSeedsRandom
                    || (spigotFound && exposedSpigotSalts.isEmpty());
        }

        public String grade() {
            if (!spigotFound && !paperDefaultsFound) return "UNKNOWN";
            boolean structOk = structuresHardened();
            if (structOk && paperFeatureSeedsRandom && paperAntiXrayEnabled
                    && !paperDualRandomBugRisk && !weakStringLevelSeed) {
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
        File paperDefaultsFile = new File(new File(serverRoot, "config"), "paper-world-defaults.yml");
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
        boolean paperFeatureSeedsRandom = false;
        boolean paperAntiXrayEnabled = false;
        int paperAntiXrayEngineMode = 1;

        if (paperDefaultsFound) {
            YamlConfiguration paper = YamlConfiguration.loadConfiguration(paperDefaultsFile);
            paperStructureSeedsRandom = paper.getBoolean("structure-seeds.generate-random-seeds-for-all", false);
            paperFeatureSeedsRandom   = paper.getBoolean("feature-seeds.generate-random-seeds-for-all", false);
            paperAntiXrayEnabled      = paper.getBoolean("anticheat.anti-xray.enabled", false);
            paperAntiXrayEngineMode   = paper.getInt("anticheat.anti-xray.engine-mode", 1);
        }

        boolean weakStringSeed = isWeakStringLevelSeed(readLevelSeed(serverPropsFile));
        boolean dualBugRisk = paperStructureSeedsRandom && paperFeatureSeedsRandom;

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
                weakStringSeed
        );
    }

    /** Generates 21 cryptographically random structure salts formatted for spigot.yml (pre-worldgen). */
    public static List<String> generateRandomSpigotSalts() {
        SecureRandom rng = new SecureRandom();
        List<String> lines = new ArrayList<>(VANILLA_SPIGOT_SALTS.size());
        for (String key : VANILLA_SPIGOT_SALTS.keySet()) {
            if (key.equals("seed-stronghold")) {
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
     * Non-empty, non-numeric {@code level-seed} strings are hashed via {@link String#hashCode()},
     * collapsing world-seed entropy from 64-bit to 32-bit.
     */
    static boolean isWeakStringLevelSeed(String levelSeed) {
        if (levelSeed == null) return false;
        String trimmed = levelSeed.trim();
        if (trimmed.isEmpty()) return false;
        try {
            Long.parseLong(trimmed);
            return false;
        } catch (NumberFormatException e) {
            return true;
        }
    }

    private static String readLevelSeed(File serverPropsFile) {
        if (!serverPropsFile.isFile()) return null;
        Properties props = new Properties();
        try (FileInputStream in = new FileInputStream(serverPropsFile)) {
            props.load(in);
            return props.getProperty("level-seed");
        } catch (IOException ignored) {
            return null;
        }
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
