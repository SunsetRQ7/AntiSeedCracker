package me.sunsetrqsv.antiseedcracker.audit;

import me.sunsetrqsv.antiseedcracker.util.McVersionUtil;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Generates a per-server cryptographic Bedrock-randomizer datapack ZIP inside a world's
 * {@code datapacks/} directory so bedrock floor/roof patterns cannot be matched against
 * vanilla {@code minecraft:bedrock_floor} / {@code minecraft:bedrock_roof} seed tables.
 *
 * <p>On Minecraft 26.3+ (where vanilla extracted bedrock rules into the standalone
 * {@code data/minecraft/worldgen/material_rule/} registry), writes exact vanilla-schema
 * {@code bedrock_floor.json} and {@code bedrock_roof.json} using string {@code result_state}
 * ({@code "minecraft:bedrock"}). On Minecraft 1.21.0-26.2, writes an era-compatible
 * {@code pack.mcmeta} and guidance notes without corrupting full {@code noise_settings},
 * and sets {@link GenerationResult#materialRuleActive()} to {@code false} so callers report
 * the limitation honestly.
 */
public final class BedrockDatapackGenerator {

    public static final String DEFAULT_FILENAME = "asc-bedrock-hardening.zip";

    private static final SecureRandom RNG = new SecureRandom();
    private static final HexFormat    HEX = HexFormat.of();

    public record GenerationResult(
            Path outputPath,
            String overworldRandomName,
            String netherFloorRandomName,
            String netherRoofRandomName,
            boolean materialRuleActive
    ) {
        public GenerationResult(
                Path outputPath,
                String overworldRandomName,
                String netherFloorRandomName,
                String netherRoofRandomName
        ) {
            this(outputPath, overworldRandomName, netherFloorRandomName, netherRoofRandomName, true);
        }
    }

    private BedrockDatapackGenerator() {}

    public static GenerationResult generateForWorld(Path worldDir) throws IOException {
        return generateForWorld(worldDir, "26.4.1");
    }

    public static GenerationResult generateForWorld(Path worldDir, String mcVersion) throws IOException {
        if (worldDir == null) {
            throw new IllegalArgumentException("worldDir must not be null");
        }
        Path levelRoot = resolveLevelRoot(worldDir);
        Path datapacksDir = levelRoot.resolve("datapacks");
        Files.createDirectories(datapacksDir);
        Path outputZip = datapacksDir.resolve(DEFAULT_FILENAME);

        boolean useMaterialRule = mcVersion == null || mcVersion.isBlank()
                || McVersionUtil.hasMaterialRuleRegistry(mcVersion);
        boolean useMinMaxFormat = mcVersion == null || mcVersion.isBlank()
                || McVersionUtil.usesMinMaxPackFormat(mcVersion);

        String floorSalt = randomHex(8);
        String roofSalt = randomHex(8);

        String floorName = "asc:bedrock_floor_" + floorSalt;
        String roofName = "asc:bedrock_roof_" + roofSalt;

        String packMcmeta = useMinMaxFormat
                ? """
                  {
                    "pack": {
                      "min_format": 88,
                      "max_format": 999,
                      "description": "AntiSeedCracker per-server bedrock pattern randomizer"
                    }
                  }
                  """
                : """
                  {
                    "pack": {
                      "pack_format": 48,
                      "supported_formats": [48, 87],
                      "description": "AntiSeedCracker per-server bedrock pattern randomizer"
                    }
                  }
                  """;

        // Vanilla MC 26.3+ standalone material_rule/bedrock_floor.json (referenced by overworld.json & nether.json)
        String bedrockFloorRule = """
                {
                  "type": "minecraft:condition",
                  "if_true": {
                    "type": "minecraft:vertical_gradient",
                    "false_at_and_above": { "above_bottom": 5 },
                    "random_name": "%s",
                    "true_at_and_below": { "above_bottom": 0 }
                  },
                  "then_run": {
                    "type": "minecraft:block",
                    "result_state": "minecraft:bedrock"
                  }
                }
                """.formatted(floorName);

        // Vanilla MC 26.3+ standalone material_rule/bedrock_roof.json (referenced by nether.json)
        String bedrockRoofRule = """
                {
                  "type": "minecraft:condition",
                  "if_true": {
                    "type": "minecraft:not",
                    "invert": {
                      "type": "minecraft:vertical_gradient",
                      "false_at_and_above": { "below_top": 0 },
                      "random_name": "%s",
                      "true_at_and_below": { "below_top": 5 }
                    }
                  },
                  "then_run": {
                    "type": "minecraft:block",
                    "result_state": "minecraft:bedrock"
                  }
                }
                """.formatted(roofName);

        String readme = """
                AntiSeedCracker Bedrock Hardening Datapack
                ==========================================
                Target MC Version           : %s
                Bedrock floor random_name   : %s (shared by Overworld and Nether floor on MC 26.3+)
                Bedrock roof random_name    : %s (Nether ceiling)
                Mode                        : %s

                Notes:
                - Takes effect on newly generated chunks after a full server restart.
                - On MC 26.3+, overrides vanilla data/minecraft/worldgen/material_rule/bedrock_floor.json
                  and bedrock_roof.json without altering terrain or biome noise_settings.
                - On MC 1.21.0-26.2, vanilla keeps bedrock inline inside noise_settings; this pack
                  contains a safe compatibility skeleton and does not modify terrain generation.
                  Upgrade to MC 26.3+ or apply a version-matched noise_settings surface_rule override.
                - Keep this ZIP private; sharing it reveals the custom random_name strings.
                """.formatted(
                mcVersion != null ? mcVersion : "26.3+",
                floorName,
                roofName,
                useMaterialRule ? "MC 26.3+ material_rule registry (active)" : "Pre-26.3 compatibility skeleton (no active override)");

        Path tmpFile = Files.createTempFile(datapacksDir, "asc-bedrock-", ".zip.tmp");
        try {
            try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(tmpFile), StandardCharsets.UTF_8)) {
                writeEntry(zos, "pack.mcmeta", packMcmeta);
                if (useMaterialRule) {
                    writeEntry(zos, "data/minecraft/worldgen/material_rule/bedrock_floor.json", bedrockFloorRule);
                    writeEntry(zos, "data/minecraft/worldgen/material_rule/bedrock_roof.json", bedrockRoofRule);
                }
                writeEntry(zos, "README.txt", readme);
            }
            Files.move(tmpFile, outputZip, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            Files.deleteIfExists(tmpFile);
            throw e;
        }

        return new GenerationResult(outputZip, floorName, floorName, roofName, useMaterialRule);
    }

    private static void writeEntry(ZipOutputStream zos, String path, String content) throws IOException {
        ZipEntry entry = new ZipEntry(path);
        zos.putNextEntry(entry);
        zos.write(content.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }

    /**
     * Resolves the root world save directory containing {@code level.dat} / {@code datapacks/}.
     * On Minecraft 26.1+ (Paper 26.x), {@code World#getWorldFolder()} returns
     * {@code <levelRoot>/dimensions/<namespace>/<dim>} instead of {@code <levelRoot>}.
     */
    static Path resolveLevelRoot(Path worldDir) {
        if (Files.isRegularFile(worldDir.resolve("level.dat"))
                || Files.isDirectory(worldDir.resolve("datapacks"))) {
            return worldDir;
        }
        Path cur = worldDir.toAbsolutePath().normalize();
        for (int depth = 0; depth < 4; depth++) {
            Path parent = cur.getParent();
            if (parent == null) break;
            if (Files.isRegularFile(parent.resolve("level.dat"))
                    || Files.isDirectory(parent.resolve("datapacks"))) {
                return parent;
            }
            cur = parent;
        }
        return worldDir;
    }

    private static String randomHex(int byteLen) {
        byte[] bytes = new byte[byteLen];
        RNG.nextBytes(bytes);
        return HEX.formatHex(bytes);
    }
}
