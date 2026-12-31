package me.sunsetrqsv.antiseedcracker.audit;

import me.sunsetrqsv.antiseedcracker.util.McVersionUtil;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Properties;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Read-only security auditor for SpongeVanilla / SpongeForge servers across MC 1.21.0–26.4.1.
 * Inspects {@code server.properties} ({@code level-seed} entropy), {@code <world>/datapacks/}
 * for active bedrock hardening overrides, and {@code config/sponge/worlds/} dimension configs.
 * Reports only what is verifiable on Sponge — never emits Paper-specific findings.
 */
public final class SpongeWorldAuditor {

    public record SpongeAuditReport(
            String detectedVersion,
            McVersionUtil.WorldLayout worldLayout,
            boolean weakLevelSeed,
            boolean bedrockDatapackDetected,
            int spongeWorldConfigCount,
            String grade,
            List<String> notes
    ) {}

    private SpongeWorldAuditor() {}

    public static String resolveLevelName(Path serverRoot) {
        if (serverRoot == null) return "world";
        Path propsFile = serverRoot.resolve("server.properties");
        if (!Files.isRegularFile(propsFile)) return "world";
        Properties props = new Properties();
        try (InputStream in = Files.newInputStream(propsFile)) {
            props.load(in);
            String configuredLevel = props.getProperty("level-name", "world").trim();
            return configuredLevel.isEmpty() ? "world" : configuredLevel;
        } catch (IOException ignored) {
            return "world";
        }
    }

    public static SpongeAuditReport auditServerRoot(Path serverRoot, String mcVersion) {
        McVersionUtil.ServerEraProfile profile = McVersionUtil.detectProfile(mcVersion);
        List<String> notes = new ArrayList<>();

        String levelName = "world";
        boolean weakSeed = false;

        if (serverRoot != null) {
            Path propsFile = serverRoot.resolve("server.properties");
            if (Files.isRegularFile(propsFile)) {
                Properties props = new Properties();
                try (InputStream in = Files.newInputStream(propsFile)) {
                    props.load(in);
                    String configuredLevel = props.getProperty("level-name", "world").trim();
                    if (!configuredLevel.isEmpty()) {
                        levelName = configuredLevel;
                    }
                    String levelSeed = props.getProperty("level-seed", "").trim();
                    weakSeed = isWeakLevelSeed(levelSeed);
                    if (weakSeed) {
                        notes.add("server.properties level-seed is low-entropy or string-hashed (32-bit String.hashCode).");
                    }
                } catch (IOException e) {
                    notes.add("Could not read server.properties: " + e.getMessage());
                }
            }
        }

        boolean bedrockDetected = false;
        if (serverRoot != null) {
            Path datapacksDir = serverRoot.resolve(levelName).resolve("datapacks");
            bedrockDetected = hasBedrockOverrideDatapack(datapacksDir);
            if (!bedrockDetected) {
                if (profile.usesMaterialRuleRegistry()) {
                    notes.add("No bedrock material_rule datapack found in " + levelName + "/datapacks/ (run /asc generate-bedrock-datapack).");
                } else {
                    notes.add("MC " + profile.normalizedVersion() + " keeps bedrock inline in noise_settings; upgrade to 26.3+ for automatic material_rule overrides.");
                }
            }
        }

        int worldConfigCount = 0;
        if (serverRoot != null) {
            Path spongeWorldsDir = serverRoot.resolve("config").resolve("sponge").resolve("worlds");
            if (Files.isDirectory(spongeWorldsDir)) {
                try (Stream<Path> walk = Files.walk(spongeWorldsDir, 6)) {
                    worldConfigCount = (int) walk
                            .filter(Files::isRegularFile)
                            .filter(p -> p.getFileName().toString().endsWith(".conf"))
                            .count();
                } catch (IOException ignored) { }
            }
        }

        String grade;
        if (weakSeed) {
            grade = "C";
        } else if (bedrockDetected) {
            grade = "A";
        } else {
            grade = "B";
        }

        return new SpongeAuditReport(
                profile.normalizedVersion(),
                profile.worldLayout(),
                weakSeed,
                bedrockDetected,
                worldConfigCount,
                grade,
                List.copyOf(notes)
        );
    }

    static boolean isWeakLevelSeed(String rawSeed) {
        if (rawSeed == null || rawSeed.isBlank()) {
            // Blank lets Minecraft generate a full 64-bit random seed.
            return false;
        }
        try {
            long numeric = Long.parseLong(rawSeed);
            // Small integers or trivial values have far less than 64-bit entropy.
            return numeric != Long.MIN_VALUE && Math.abs(numeric) < 1_000_000_000L;
        } catch (NumberFormatException e) {
            // Non-numeric strings are hashed with Java String.hashCode() (only 32 bits).
            return true;
        }
    }

    private static boolean hasBedrockOverrideDatapack(Path datapacksDir) {
        if (datapacksDir == null || !Files.isDirectory(datapacksDir)) {
            return false;
        }
        try (Stream<Path> entries = Files.list(datapacksDir)) {
            for (Path entry : entries.toList()) {
                if (Files.isDirectory(entry)) {
                    if (Files.isRegularFile(entry.resolve("data/minecraft/worldgen/material_rule/bedrock_floor.json"))
                            || Files.isRegularFile(entry.resolve("data/minecraft/worldgen/material_rule/bedrock_roof.json"))) {
                        return true;
                    }
                } else if (entry.getFileName().toString().endsWith(".zip")) {
                    if (zipContainsBedrockRule(entry)) {
                        return true;
                    }
                }
            }
        } catch (IOException ignored) { }
        return false;
    }

    private static boolean zipContainsBedrockRule(Path zipPath) {
        try (ZipFile zip = new ZipFile(zipPath.toFile())) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName();
                if (name.endsWith("worldgen/material_rule/bedrock_floor.json")
                        || name.endsWith("worldgen/material_rule/bedrock_roof.json")) {
                    return true;
                }
            }
        } catch (IOException ignored) { }
        return false;
    }
}
