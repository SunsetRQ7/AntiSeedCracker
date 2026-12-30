package me.sunsetrqsv.antiseedcracker.audit;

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
 * <p>Paper's {@code structure-seeds} and {@code feature-seeds} do NOT randomize bedrock.
 * Placing a server-unique {@code random_name} under {@code data/minecraft/worldgen/material_rule/}
 * breaks standard bedrock seed-cracker lookup tables for newly generated chunks while keeping
 * bedrock heights (Y=-64..-60 in the Overworld, Y=0..4 and Y=123..127 in the Nether) 100% vanilla.
 */
public final class BedrockDatapackGenerator {

    public static final String DEFAULT_FILENAME = "asc-bedrock-hardening.zip";

    private static final SecureRandom RNG = new SecureRandom();
    private static final HexFormat    HEX = HexFormat.of();

    public record GenerationResult(
            Path outputPath,
            String overworldRandomName,
            String netherFloorRandomName,
            String netherRoofRandomName
    ) {}

    private BedrockDatapackGenerator() {}

    public static GenerationResult generateForWorld(Path worldDir) throws IOException {
        if (worldDir == null) {
            throw new IllegalArgumentException("worldDir must not be null");
        }
        Path levelRoot = resolveLevelRoot(worldDir);
        Path datapacksDir = levelRoot.resolve("datapacks");
        Files.createDirectories(datapacksDir);
        Path outputZip = datapacksDir.resolve(DEFAULT_FILENAME);

        String owSalt = randomHex(8);
        String nfSalt = randomHex(8);
        String nrSalt = randomHex(8);

        String owName = "asc:bedrock_floor_" + owSalt;
        String nfName = "asc:nether_floor_" + nfSalt;
        String nrName = "asc:nether_roof_" + nrSalt;

        String packMcmeta = """
                {
                  "pack": {
                    "pack_format": 61,
                    "min_format": 48,
                    "max_format": 999,
                    "description": "AntiSeedCracker per-server cryptographic bedrock randomizer"
                  }
                }
                """;

        String overworldRule = """
                {
                  "type": "minecraft:condition",
                  "if_true": {
                    "type": "minecraft:vertical_gradient",
                    "random_name": "%s",
                    "true_at_and_below": { "above_bottom": 0 },
                    "false_at_and_above": { "above_bottom": 5 }
                  },
                  "then_run": {
                    "type": "minecraft:block",
                    "result_state": { "Name": "minecraft:bedrock" }
                  }
                }
                """.formatted(owName);

        String netherRule = """
                {
                  "type": "minecraft:sequence",
                  "sequence": [
                    {
                      "type": "minecraft:condition",
                      "if_true": {
                        "type": "minecraft:vertical_gradient",
                        "random_name": "%s",
                        "true_at_and_below": { "above_bottom": 0 },
                        "false_at_and_above": { "above_bottom": 5 }
                      },
                      "then_run": {
                        "type": "minecraft:block",
                        "result_state": { "Name": "minecraft:bedrock" }
                      }
                    },
                    {
                      "type": "minecraft:condition",
                      "if_true": {
                        "type": "minecraft:not",
                        "invert": {
                          "type": "minecraft:vertical_gradient",
                          "random_name": "%s",
                          "true_at_and_below": { "below_top": 5 },
                          "false_at_and_above": { "below_top": 0 }
                        }
                      },
                      "then_run": {
                        "type": "minecraft:block",
                        "result_state": { "Name": "minecraft:bedrock" }
                      }
                    }
                  ]
                }
                """.formatted(nfName, nrName);

        String readme = """
                AntiSeedCracker Bedrock Hardening Datapack
                ==========================================
                Overworld floor random_name : %s
                Nether floor random_name    : %s
                Nether roof random_name     : %s

                Notes:
                - Takes effect on newly generated chunks after a full server restart.
                - Keep this ZIP private; sharing it reveals the custom random_name strings.
                """.formatted(owName, nfName, nrName);

        Path tmpFile = Files.createTempFile(datapacksDir, "asc-bedrock-", ".zip.tmp");
        try {
            try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(tmpFile), StandardCharsets.UTF_8)) {
                writeEntry(zos, "pack.mcmeta", packMcmeta);
                writeEntry(zos, "data/minecraft/worldgen/material_rule/overworld_bedrock.json", overworldRule);
                writeEntry(zos, "data/minecraft/worldgen/material_rule/nether_bedrock.json", netherRule);
                writeEntry(zos, "README.txt", readme);
            }
            Files.move(tmpFile, outputZip, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            Files.deleteIfExists(tmpFile);
            throw e;
        }

        return new GenerationResult(outputZip, owName, nfName, nrName);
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
