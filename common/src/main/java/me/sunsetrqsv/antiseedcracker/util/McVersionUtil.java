package me.sunsetrqsv.antiseedcracker.util;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses Minecraft Java Edition version strings spanning both legacy {@code 1.21.x}
 * and {@code YY.D[.H]} ({@code 26.1}–{@code 26.4.1}+) eras and provides exact feature-gate
 * predicates and runtime era profiles for world layout, worldgen datapacks, Paper config
 * schema, and protocol changes.
 */
public final class McVersionUtil {

    private static final Pattern SEMVER_PATTERN = Pattern.compile("(\\d+)\\.(\\d+)(?:\\.(\\d+))?");

    private McVersionUtil() {}

    /** On-disk dimension storage layout used by the running Minecraft server. */
    public enum WorldLayout {
        /** MC 1.21.0–1.21.11: {@code world/}, {@code world_nether/DIM-1/}, {@code world_the_end/DIM1/} (or {@code world/DIM-1/}). */
        LEGACY_DIM_DIRS,
        /** MC 26.1+: {@code world/dimensions/<namespace>/<dimension>/}. */
        DIMENSIONS_NAMESPACE_DIRS
    }

    /**
     * Runtime compatibility profile detected at startup so both Bukkit and Sponge JARs
     * automatically adapt to the active Minecraft era without manual configuration.
     */
    public record ServerEraProfile(
            String normalizedVersion,
            WorldLayout worldLayout,
            boolean usesMaterialRuleRegistry,
            boolean usesMinMaxPackFormat,
            boolean hasNativeHashedSeedRemoval,
            int playerAbsorptionIndex,
            int enchantmentMenuTypeId
    ) {
        public String summary() {
            String layout = worldLayout == WorldLayout.DIMENSIONS_NAMESPACE_DIRS
                    ? "dimensions/<ns>/<dim>" : "legacy DIM dirs";
            String bedrock = usesMaterialRuleRegistry ? "material_rule" : "inline noise_settings";
            String seed = hasNativeHashedSeedRemoval ? "native-removed" : "spoofed";
            return "MC " + normalizedVersion
                    + " [layout=" + layout
                    + ", bedrock=" + bedrock
                    + ", hashedSeed=" + seed
                    + ", absorptionIdx=" + playerAbsorptionIndex
                    + ", enchantMenu=" + enchantmentMenuTypeId + "]";
        }
    }

    public record ParsedVersion(int major, int minor, int patch) implements Comparable<ParsedVersion> {
        @Override
        public int compareTo(ParsedVersion o) {
            int c = Integer.compare(this.major, o.major);
            if (c != 0) return c;
            c = Integer.compare(this.minor, o.minor);
            if (c != 0) return c;
            return Integer.compare(this.patch, o.patch);
        }

        public boolean isAtLeast(int maj, int min, int pat) {
            return compareTo(new ParsedVersion(maj, min, pat)) >= 0;
        }

        public boolean isBelow(int maj, int min, int pat) {
            return compareTo(new ParsedVersion(maj, min, pat)) < 0;
        }

        @Override
        public String toString() {
            return major + "." + minor + "." + patch;
        }
    }

    /**
     * Extracts the first {@code major.minor[.patch]} tuple from a server version string
     * (e.g. {@code "1.21.11"}, {@code "26.4.1-R0.1-SNAPSHOT"}, {@code "git-Paper-94 (MC: 26.4.1)"}).
     */
    public static ParsedVersion parse(String rawVersion) {
        if (rawVersion == null || rawVersion.isBlank()) {
            return new ParsedVersion(0, 0, 0);
        }
        String candidate = rawVersion;
        int mcIdx = rawVersion.indexOf("MC:");
        if (mcIdx >= 0) {
            candidate = rawVersion.substring(mcIdx + 3);
        }
        Matcher m = SEMVER_PATTERN.matcher(candidate);
        if (!m.find()) {
            return new ParsedVersion(0, 0, 0);
        }
        int major = Integer.parseInt(m.group(1));
        int minor = Integer.parseInt(m.group(2));
        int patch = m.group(3) != null ? Integer.parseInt(m.group(3)) : 0;
        return new ParsedVersion(major, minor, patch);
    }

    /**
     * Builds the runtime {@link ServerEraProfile} for any Minecraft version string from 1.21.0 through 26.4.1+.
     */
    public static ServerEraProfile detectProfile(String rawVersion) {
        ParsedVersion v = parse(rawVersion);
        String normalized;
        if (v.major() == 0 && v.minor() == 0 && v.patch() == 0) {
            normalized = "unknown";
        } else if (v.patch() == 0 && v.major() >= 26) {
            normalized = v.major() + "." + v.minor();
        } else {
            normalized = v.major() + "." + v.minor() + "." + v.patch();
        }

        WorldLayout layout = v.isAtLeast(26, 1, 0)
                ? WorldLayout.DIMENSIONS_NAMESPACE_DIRS
                : WorldLayout.LEGACY_DIM_DIRS;
        boolean materialRule = v.isAtLeast(26, 3, 0);
        boolean minMaxPack = v.isAtLeast(26, 1, 0)
                || (v.major() == 1 && v.minor() == 21 && v.patch() >= 9)
                || v.major() > 1;
        boolean nativeHashedSeedRemoved = v.isAtLeast(26, 4, 0);
        // MC 1.21.9 introduced Avatar between LivingEntity and Player, shifting absorption metadata 15 -> 17.
        int absorptionIndex = (v.isAtLeast(26, 1, 0) || v.isAtLeast(1, 21, 9)) ? 17 : 15;
        // MC 26.4 shifted MenuType minecraft:enchantment from 13 -> 14.
        int enchantMenuId = v.isAtLeast(26, 4, 0) ? 14 : 13;

        return new ServerEraProfile(
                normalized,
                layout,
                materialRule,
                minMaxPack,
                nativeHashedSeedRemoved,
                absorptionIndex,
                enchantMenuId
        );
    }

    /** MC 26.1+ moved dimensions to {@code world/dimensions/<ns>/<key>/}. */
    public static boolean hasNewWorldLayout(String version) {
        return parse(version).isAtLeast(26, 1, 0);
    }

    /** MC 26.3+ split bedrock surface rules into {@code data/minecraft/worldgen/material_rule/}. */
    public static boolean hasMaterialRuleRegistry(String version) {
        return parse(version).isAtLeast(26, 3, 0);
    }

    /** MC 26.3+ added {@code minecraft:abandoned_camp} structure set. */
    public static boolean hasAbandonedCamp(String version) {
        return parse(version).isAtLeast(26, 3, 0);
    }

    /** Paper 26.4+ merged {@code bukkit.yml}/{@code spigot.yml} into {@code paper-world-defaults.yml}. */
    public static boolean hasMergedPaperConfig(String version) {
        return parse(version).isAtLeast(26, 4, 0);
    }

    /** MC 26.4+ removed {@code hashedSeed} from {@code JOIN_GAME} and {@code RESPAWN}. */
    public static boolean hasRemovedHashedSeed(String version) {
        return parse(version).isAtLeast(26, 4, 0);
    }

    /**
     * MC 1.21.9+ (datapack format 88+) replaced {@code pack_format}/{@code supported_formats}
     * with {@code min_format}/{@code max_format}.
     */
    public static boolean usesMinMaxPackFormat(String version) {
        ParsedVersion v = parse(version);
        return v.isAtLeast(26, 1, 0) || (v.major() == 1 && v.minor() == 21 && v.patch() >= 9) || v.major() > 1;
    }
}
