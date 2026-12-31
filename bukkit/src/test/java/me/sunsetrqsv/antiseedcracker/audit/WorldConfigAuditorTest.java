package me.sunsetrqsv.antiseedcracker.audit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class WorldConfigAuditorTest {

    @Test
    void isVanillaDefaultHandlesNumbersStringsAndNulls() {
        assertTrue(WorldConfigAuditor.isVanillaDefault(10387312, 10387312));
        assertTrue(WorldConfigAuditor.isVanillaDefault(10387312L, 10387312));
        assertFalse(WorldConfigAuditor.isVanillaDefault(99999999, 10387312));

        assertTrue(WorldConfigAuditor.isVanillaDefault("default", "default"));
        assertTrue(WorldConfigAuditor.isVanillaDefault(" DEFAULT ", "default"));
        assertFalse(WorldConfigAuditor.isVanillaDefault("12345678", "default"));

        assertTrue(WorldConfigAuditor.isVanillaDefault(null, 10387312));
    }

    @Test
    void detectsWeakStringAndShortNumericLevelSeeds() {
        assertFalse(WorldConfigAuditor.isWeakLevelSeed(null));
        assertFalse(WorldConfigAuditor.isWeakLevelSeed(""));
        assertFalse(WorldConfigAuditor.isWeakLevelSeed("   "));
        assertFalse(WorldConfigAuditor.isWeakLevelSeed("8472910472910472910"));
        assertFalse(WorldConfigAuditor.isWeakLevelSeed("-9223372036854775808"));

        assertTrue(WorldConfigAuditor.isWeakLevelSeed("mycoolserver"));
        assertTrue(WorldConfigAuditor.isWeakLevelSeed("12345abc"));
        assertTrue(WorldConfigAuditor.isWeakLevelSeed("0"));
        assertTrue(WorldConfigAuditor.isWeakLevelSeed("42"));
        assertTrue(WorldConfigAuditor.isWeakLevelSeed("-123456"));
    }

    @Test
    void generateRandomSpigotSaltsCoversAll22VanillaSalts() {
        List<String> salts = WorldConfigAuditor.generateRandomSpigotSalts();
        assertEquals(22, salts.size());
        assertTrue(salts.stream().anyMatch(s -> s.trim().startsWith("seed-village:")));
        assertTrue(salts.stream().anyMatch(s -> s.trim().startsWith("seed-stronghold:")));
        assertTrue(salts.stream().anyMatch(s -> s.trim().startsWith("seed-trialchambers:")));
        assertTrue(salts.stream().anyMatch(s -> s.trim().startsWith("seed-abandonedcamp:")));
    }

    @Test
    void generateRandomPaper264SaltsCoversAllStructureSetsAndSlimeSeed() {
        List<String> lines = WorldConfigAuditor.generateRandomPaper264Salts();
        assertTrue(lines.stream().anyMatch(s -> s.trim().equals("structure-seeds:")));
        assertTrue(lines.stream().anyMatch(s -> s.trim().startsWith("minecraft:villages:")));
        assertTrue(lines.stream().anyMatch(s -> s.trim().startsWith("minecraft:abandoned_camp:")));
        assertTrue(lines.stream().anyMatch(s -> s.trim().startsWith("minecraft:strongholds:")));
        assertTrue(lines.stream().anyMatch(s -> s.trim().startsWith("slime-chunk-seed:")));
    }

    @Test
    void clearsPaper14587RiskAndAuditsPaperGlobalAndBedrockDatapacks(@TempDir Path root) throws Exception {
        Path configDir = Files.createDirectories(root.resolve("config"));
        Files.writeString(configDir.resolve("paper-world-defaults.yml"), """
                structure-seeds:
                  generate-random-seeds-for-all: true
                feature-seeds:
                  generate-random-seeds-for-all: true
                entities:
                  spawning:
                    slime-chunk-seed: 739104827
                anticheat:
                  anti-xray:
                    enabled: true
                    engine-mode: 2
                """);
        Files.writeString(configDir.resolve("paper-global.yml"), """
                anticheat:
                  obfuscation:
                    items:
                      enable-item-obfuscation: true
                      all-models:
                        dont-obfuscate:
                          - minecraft:lodestone_tracker
                unsupported-settings:
                  oversized-item-component-sanitizer:
                    dont-sanitize:
                      - minecraft:container
                """);

        // Before workaround: per-dimension paper-world.yml has 0 feature-seeds -> bug risk flagged & grade capped at B.
        WorldConfigAuditor.AuditReport before = WorldConfigAuditor.auditServerRoot(root.toFile());
        assertTrue(before.paperDualRandomBugRisk());
        assertEquals(0, before.featureSeedsInWorldCount());
        assertTrue(before.paperItemObfuscationEnabled());
        assertTrue(before.paperSanitizerBypassRisk());
        assertTrue(before.paperLodestoneUnobfuscated());
        assertFalse(before.bedrockDatapackDetected());
        assertEquals("B", before.grade());

        // After workaround + 26.3+ bedrock material_rule datapack installed.
        Path overworld = Files.createDirectories(root.resolve("world/dimensions/minecraft/overworld"));
        Files.writeString(overworld.resolve("paper-world.yml"), """
                feature-seeds:
                  features:
                    minecraft:ore_diamond: 123456789
                    minecraft:ore_iron_upper: 987654321
                """);
        Path bedrockRule = Files.createDirectories(
                root.resolve("world/datapacks/bedrock_shield/data/minecraft/worldgen/material_rule"));
        Files.writeString(bedrockRule.resolve("overworld.json"), "{}");

        WorldConfigAuditor.AuditReport after = WorldConfigAuditor.auditServerRoot(root.toFile());
        assertFalse(after.paperDualRandomBugRisk());
        assertTrue(after.featureSeedsVerifiedInWorld());
        assertEquals(2, after.featureSeedsInWorldCount());
        assertTrue(after.bedrockDatapackDetected());
        assertEquals("A", after.grade()); // sanitizer bypass + unobfuscated lodestone cap grade at A
    }

    @Test
    void auditReportGradesMatchHardeningPostureAndEdgeCases() {
        var unknown = new WorldConfigAuditor.AuditReport(
                false, 22, 0, List.of(), false, false, false, false, 1, false, false, false, 0, false, false, false, false);
        assertEquals("UNKNOWN", unknown.grade());

        var aPlus = new WorldConfigAuditor.AuditReport(
                true, 22, 22, List.of(), true, false, true, true, 3, false, false, false, 261, true, false, false, true);
        assertEquals("A+", aPlus.grade());

        // Paper 26.4 dual-randomizer bug #14587 drops grade to B until feature-seeds are actually written.
        var dualBugRisk = new WorldConfigAuditor.AuditReport(
                false, 22, 0, List.of(), true, true, true, true, 2, true, false, false, 0, false, false, false, false);
        assertTrue(dualBugRisk.structuresHardened());
        assertEquals("B", dualBugRisk.grade());

        // Low-entropy level-seed caps grade at A.
        var weakSeed = new WorldConfigAuditor.AuditReport(
                true, 22, 22, List.of(), true, false, true, true, 2, false, true, false, 261, false, false, false, false);
        assertEquals("A", weakSeed.grade());

        // Paper 26.4 vanilla slime-chunk-seed (987234911) caps grade at A.
        var exposedSlime = new WorldConfigAuditor.AuditReport(
                false, 22, 0, List.of(), true, true, true, true, 2, false, false, true, 261, false, false, false, false);
        assertEquals("A", exposedSlime.grade());

        var b = new WorldConfigAuditor.AuditReport(
                true, 22, 17, List.of("seed-village"), true, false, false, false, 1, false, false, false, 0, false, false, false, false);
        assertEquals("B", b.grade());

        var c = new WorldConfigAuditor.AuditReport(
                true, 22, 2, List.of("seed-village"), true, false, false, false, 1, false, false, false, 0, false, false, false, false);
        assertEquals("C", c.grade());

        var d = new WorldConfigAuditor.AuditReport(
                true, 22, 0, List.of("seed-village"), true, false, false, false, 1, false, false, false, 0, false, false, false, false);
        assertEquals("D", d.grade());
    }

    @Test
    void flagsOmittedSlimeChunkSeedOnPaper264WithoutSpigotYml(@TempDir Path root) throws Exception {
        Path configDir = Files.createDirectories(root.resolve("config"));
        Files.writeString(configDir.resolve("paper-world-defaults.yml"), """
                structure-seeds:
                  generate-random-seeds-for-all: true
                feature-seeds:
                  generate-random-seeds-for-all: true
                anticheat:
                  anti-xray:
                    enabled: true
                """);
        Path overworld = Files.createDirectories(root.resolve("world/dimensions/minecraft/overworld"));
        Files.writeString(overworld.resolve("paper-world.yml"), """
                feature-seeds:
                  features:
                    minecraft:ore_diamond: 123456789
                """);

        WorldConfigAuditor.AuditReport report = WorldConfigAuditor.auditServerRoot(root.toFile());
        assertTrue(report.exposedPaperSlimeSeed(), "Paper 26.4+ omitting slime-chunk-seed uses vanilla 987234911");
        assertEquals("A", report.grade());
    }
}
