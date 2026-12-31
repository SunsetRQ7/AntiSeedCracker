package me.sunsetrqsv.antiseedcracker;

import me.sunsetrqsv.antiseedcracker.audit.WorldConfigAuditor;
import me.sunsetrqsv.antiseedcracker.config.PluginConfig;
import me.sunsetrqsv.antiseedcracker.database.DatabaseManager;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor;
import me.sunsetrqsv.antiseedcracker.packets.GlobalSoundCoordInterceptor;
import me.sunsetrqsv.antiseedcracker.packets.MapSeedInterceptor;
import me.sunsetrqsv.antiseedcracker.util.CommandUtil;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

final class SunriseEditionTest {

    @Test
    void abandonedCampBiomeVariantsCollapseToSingleCanonicalCategory() {
        assertEquals("abandoned_camp",
                StructureReconMonitor.canonicalStructureCategory("minecraft:abandoned_camp_pale_garden"));
        assertEquals("abandoned_camp",
                StructureReconMonitor.canonicalStructureCategory("abandoned_camp_dappled_forest"));
        assertEquals("abandoned_camp",
                StructureReconMonitor.canonicalStructureCategory("abandoned_camp_bamboo_jungle"));
        assertEquals(9.0, StructureReconMonitor.liftableBitWeight("abandoned_camp"));
        assertEquals(9.0, StructureReconMonitor.regularBitWeight("abandoned_camp"));
    }

    @Test
    void paper264VanillaSaltsAreNotCountedAsHardenedAndBypassCapsGrade() throws Exception {
        Path root = Files.createTempDirectory("asc-audit-264-");
        try {
            Path cfgDir = Files.createDirectories(root.resolve("config"));
            // 21 structure sets present, but all set to vanilla defaults -> MUST NOT pass structuresHardened.
            String vanillaSets = """
                    structure-seeds:
                      generate-random-seeds-for-all: false
                      structure-sets:
                        minecraft:villages: 10387312
                        minecraft:desert_pyramids: 14357617
                        minecraft:igloos: 14357618
                        minecraft:jungle_temples: 14357619
                        minecraft:swamp_huts: 14357620
                        minecraft:ocean_monuments: 10387313
                        minecraft:shipwrecks: 165745295
                        minecraft:ocean_ruins: 14357621
                        minecraft:pillager_outposts: 165745296
                        minecraft:end_cities: 10387313
                        minecraft:nether_complexes: 30084232
                        minecraft:woodland_mansions: 10387319
                        minecraft:nether_fossils: 14357921
                        minecraft:ruined_portals: 34222645
                        minecraft:ancient_cities: 20083232
                        minecraft:trail_ruins: 83469867
                        minecraft:trial_chambers: 94251327
                        minecraft:abandoned_camp: 91231127
                        minecraft:buried_treasures: 10387320
                        minecraft:mineshafts: default
                        minecraft:strongholds: default
                    feature-seeds:
                      generate-random-seeds-for-all: true
                    anticheat:
                      anti-xray:
                        enabled: true
                        engine-mode: 2
                    entities:
                      spawning:
                        slime-chunk-seed: 777777777777
                    """;
            Files.writeString(cfgDir.resolve("paper-world-defaults.yml"), vanillaSets);

            WorldConfigAuditor.AuditReport vanillaReport = WorldConfigAuditor.auditServerRoot(root.toFile());
            assertFalse(vanillaReport.paperStructureSeedsRandom(),
                    "Vanilla Paper 26.4+ structure salts must NOT be treated as hardened.");
            assertFalse(vanillaReport.structuresHardened());

            // Now write randomized Paper 26.4+ salts + sanitizer bypass -> grade must be capped at A, not A+.
            StringBuilder randomYaml = new StringBuilder();
            for (String line : WorldConfigAuditor.generateRandomPaper264Salts()) {
                randomYaml.append(line).append('\n');
            }
            randomYaml.append("""
                    feature-seeds:
                      generate-random-seeds-for-all: true
                    anticheat:
                      anti-xray:
                        enabled: true
                        engine-mode: 2
                    """);
            Files.writeString(cfgDir.resolve("paper-world-defaults.yml"), randomYaml.toString());
            Files.writeString(cfgDir.resolve("paper-global.yml"), """
                    unsupported-settings:
                      oversized-item-component-sanitizer:
                        dont-sanitize:
                          - minecraft:container
                    """);

            WorldConfigAuditor.AuditReport bypassReport = WorldConfigAuditor.auditServerRoot(root.toFile());
            assertTrue(bypassReport.paperStructureSeedsRandom());
            assertTrue(bypassReport.paperSanitizerBypassRisk());
            assertEquals("A", bypassReport.grade(),
                    "Sanitizer bypass risk must cap audit grade at A instead of A+.");
        } finally {
            try (var walk = Files.walk(root)) {
                walk.sorted((a, b) -> b.compareTo(a)).forEach(p -> p.toFile().delete());
            }
        }
    }

    @Test
    void soundInterceptorSeparatesRaidHornPitchFromLightningPitch() {
        assertTrue(GlobalSoundCoordInterceptor.isThunderSoundKey("minecraft:entity.lightning_bolt.thunder"));
        assertTrue(GlobalSoundCoordInterceptor.isThunderSoundKey("minecraft:event.raid.horn"));
        assertTrue(GlobalSoundCoordInterceptor.isLightningPitchSoundKey("minecraft:entity.lightning_bolt.thunder"));
        assertFalse(GlobalSoundCoordInterceptor.isLightningPitchSoundKey("minecraft:event.raid.horn"),
                "Raid horn must preserve vanilla pitch to avoid audio-tell fingerprinting.");
    }

    @Test
    void mapDecorationMatcherCoversExtendedStructuresAndCachesResults() {
        assertTrue(MapSeedInterceptor.isStructureDecorationName("minecraft:abandoned_camp_pale_garden"));
        assertTrue(MapSeedInterceptor.isStructureDecorationName("minecraft:igloo"));
        assertTrue(MapSeedInterceptor.isStructureDecorationName("minecraft:shipwreck"));
        assertTrue(MapSeedInterceptor.isStructureDecorationName("minecraft:trail_ruins"));
        assertTrue(MapSeedInterceptor.isStructureDecorationName("minecraft:buried_treasure"));
        assertFalse(MapSeedInterceptor.isStructureDecorationName("minecraft:player"));
        assertFalse(MapSeedInterceptor.isStructureDecorationName("minecraft:frame"));
    }

    @Test
    void databaseManagerSurvivesDeletedLogsDirectoryWithoutWarnings(@TempDir Path tempDir) throws Exception {
        Logger testLog = Logger.getLogger("ASC-Sunrise-Test-" + System.nanoTime());
        testLog.setUseParentHandlers(false);
        List<LogRecord> warnings = new CopyOnWriteArrayList<>();
        testLog.addHandler(new Handler() {
            @Override public void publish(LogRecord record) {
                if (record.getLevel().intValue() >= Level.WARNING.intValue()) {
                    warnings.add(record);
                }
            }
            @Override public void flush() {}
            @Override public void close() {}
        });

        DatabaseManager db = new DatabaseManager(tempDir.toFile(), testLog);
        db.init();
        try {
            // Delete logs/ directory while DatabaseManager is active
            Path logsDir = tempDir.resolve("logs");
            Files.deleteIfExists(logsDir);
            assertFalse(Files.exists(logsDir));

            assertTrue(db.getStats().isEmpty());
            assertTrue(db.getRecentEvents(10).isEmpty());
            assertEquals(0, db.pruneOldEvents(30));
            assertTrue(warnings.isEmpty(), "Expected 0 warnings when logs/ dir is missing: " + warnings);

            // Writing a new event must seamlessly recreate logs/ and persist cleanly
            db.logEvent(DatabaseManager.EventType.SEED_COMMAND_BLOCKED,
                    "00000000-0000-0000-0000-000000000001", "Tester", "world", "tab\tnewline\ncheck");
            db.close();

            Map<String, Long> stats = db.getStats();
            assertEquals(1L, stats.get("SEED_COMMAND_BLOCKED"));
            List<DatabaseManager.AuditRecord> recent = db.getRecentEvents(5);
            assertEquals(1, recent.size());
            assertEquals("tab newline check", recent.get(0).detail());
        } finally {
            db.close();
        }
    }

    @Test
    void commandUtilSinglePassNormalizeRootMatchesExpectedOutputs() {
        assertEquals("seed", CommandUtil.normalizeRoot("  ///minecraft:SEED  "));
        assertEquals("locate structure minecraft:stronghold",
                CommandUtil.normalizeRoot("/minecraft:LOCATE structure minecraft:stronghold"));
        assertEquals("mv info", CommandUtil.normalizeRoot("  /multiverse-core:mv info  "));
        assertEquals("", CommandUtil.normalizeRoot("   ///   "));
        assertEquals("", CommandUtil.normalizeRoot(null));
    }

    @Test
    void pluginConfigScrubMapPixelsDefaultsFalseAndReadsTrue() {
        YamlConfiguration def = new YamlConfiguration();
        assertFalse(new PluginConfig(def).isTreasureMapScrubMapPixels());

        YamlConfiguration enabled = new YamlConfiguration();
        enabled.set("treasure_map_protection.scrub_map_pixels", true);
        assertTrue(new PluginConfig(enabled).isTreasureMapScrubMapPixels());
    }
}
