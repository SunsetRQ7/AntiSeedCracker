package me.sunsetrqsv.antiseedcracker;

import me.sunsetrqsv.antiseedcracker.config.ConfigMigrator;
import me.sunsetrqsv.antiseedcracker.database.DatabaseManager;
import me.sunsetrqsv.antiseedcracker.listeners.PlayerSessionListener;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor;
import me.sunsetrqsv.antiseedcracker.packets.MapSeedInterceptor;
import me.sunsetrqsv.antiseedcracker.report.DiagnosticReportGenerator;
import me.sunsetrqsv.antiseedcracker.seed.SeedManager;
import me.sunsetrqsv.antiseedcracker.util.CommandUtil;
import me.sunsetrqsv.antiseedcracker.util.UpdateChecker;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class AuditRegressionTest {

    @Test
    void commandUtilBlocksMidTokenQuoteAndUnclosedBracketBypasses() {
        assertEquals("seed", CommandUtil.resolveExecuteTarget(
                "execute if score a'b obj matches 1 run seed"));
        assertEquals("seed", CommandUtil.resolveExecuteTarget(
                "execute store result score foo\"bar obj run seed"));
        assertEquals("seed", CommandUtil.resolveExecuteTarget(
                "execute if score a[b obj matches 1 run seed"));
        assertEquals("seed", CommandUtil.resolveExecuteTarget(
                "execute if score a{b obj matches 1 run seed"));
    }

    @Test
    void playerSessionListenerRejectsUppercaseLocateTargets() {
        assertNull(PlayerSessionListener.parseLocateQuery("locate structure minecraft:Stronghold"));
        assertNull(PlayerSessionListener.parseLocateQuery("LOCATE structure stronghold"));
        assertNotNull(PlayerSessionListener.parseLocateQuery("locate structure minecraft:stronghold"));
    }

    @Test
    void seedManagerHandlesThinWorldsAndExtremeDistances() {
        SeedManager sm = new SeedManager(null, Logger.getAnonymousLogger());
        UUID world = UUID.randomUUID();
        int[] xyz = sm.deriveDeterministicFakeStronghold(
                world, 29_999_000, -29_999_000, 0, 12, Integer.MAX_VALUE, Integer.MAX_VALUE);
        assertTrue(xyz[1] >= 0 && xyz[1] < 12, "y must stay strictly inside thin world bounds: " + xyz[1]);
        assertTrue(Math.abs(xyz[0]) <= 29_999_983, "x must fold inward from world border: " + xyz[0]);
        assertTrue(Math.abs(xyz[2]) <= 29_999_983, "z must fold inward from world border: " + xyz[2]);
    }

    @Test
    void mapSeedInterceptorGuardsNonFiniteAndNullTypeName() {
        double nanVal = MapSeedInterceptor.fakeWorldCoord(42L, 7, null, Double.NaN, 100.0, false);
        assertTrue(Double.isFinite(nanVal));
        double infVal = MapSeedInterceptor.fakeWorldCoord(42L, 7, "stronghold", Double.POSITIVE_INFINITY, 0.0, false);
        assertTrue(Double.isFinite(infVal));
        assertDoesNotThrow(() -> MapSeedInterceptor.fakeCoordinate(42L, 7, null, (byte) 10, (byte) -10, false));
    }

    @Test
    void structureReconMonitorGuardsNaNAndTimestampOverflow() {
        List<StructureReconMonitor.VisitSample> samples = List.of(
                new StructureReconMonitor.VisitSample(Long.MIN_VALUE + 10, "village", 0, 0, Double.NaN, Double.NaN, 1.0),
                new StructureReconMonitor.VisitSample(Long.MAX_VALUE - 10, "pyramid", 100, 50, 10.0, 5.0, 1.0),
                new StructureReconMonitor.VisitSample(Long.MAX_VALUE - 5, "igloo", 200, -50, 10.0, 5.0, 1.0)
        );
        StructureReconMonitor.ReconEvaluation eval = StructureReconMonitor.evaluateVisits(samples, 0, 0);
        assertTrue(Double.isFinite(eval.score()), "Score must remain finite even with NaN/extreme inputs");
    }

    @Test
    void updateCheckerComparesPreReleasesAndBlankStrings() {
        assertTrue(UpdateChecker.isNewerVersion("6.3.0-beta.2", "6.3.0-beta.1"));
        assertFalse(UpdateChecker.isNewerVersion("6.3.0-beta.1", "6.3.0-beta.2"));
        assertTrue(UpdateChecker.isNewerVersion("6.3.0", "6.3.0-rc.1"));
        assertFalse(UpdateChecker.isNewerVersion("   ", "6.3.0"));
        assertFalse(UpdateChecker.isNewerVersion("6.3.0", ""));
    }

    @Test
    void configMigratorRefusesToOverwriteCorruptedYaml(@TempDir Path tempDir) throws IOException {
        File cfg = tempDir.resolve("config.yml").toFile();
        String broken = "config_version: 5\n  broken: [unclosed\n";
        Files.writeString(cfg.toPath(), broken, StandardCharsets.UTF_8);
        String defaults = "config_version: 6\nstealth_mode: true\n";
        boolean migrated = ConfigMigrator.migrateIfNeeded(
                cfg, new ByteArrayInputStream(defaults.getBytes(StandardCharsets.UTF_8)), Logger.getAnonymousLogger());
        assertFalse(migrated, "Corrupted YAML must not be overwritten with factory defaults");
        assertEquals(broken, Files.readString(cfg.toPath(), StandardCharsets.UTF_8));
    }

    @Test
    void databaseManagerSkipsTodayLogOnPruneAndHandlesZeroMaxAge(@TempDir Path tempDir) throws IOException {
        DatabaseManager db = new DatabaseManager(tempDir.toFile(), Logger.getAnonymousLogger());
        db.init();
        String today = LocalDate.ofEpochDay(Math.floorDiv(System.currentTimeMillis(), 86_400_000L))
                .format(DateTimeFormatter.ISO_LOCAL_DATE);
        Path todayFile = tempDir.resolve("logs").resolve("events-" + today + ".log");
        Files.writeString(todayFile, "1\tSEED_COMMAND_BLOCKED\tu\tn\tw\td\n", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(todayFile, FileTime.from(Instant.now().minusSeconds(10 * 86_400L)));
        assertEquals(0, db.pruneOldEvents(0));
        assertEquals(0, db.pruneOldEvents(1));
        assertTrue(Files.exists(todayFile), "Today's active log file must never be pruned");
        db.close();
    }

    @Test
    void diagnosticReportGeneratorStripsBidiMarks() {
        String cleaned = DiagnosticReportGenerator.sanitizeText("ok\u200E\u200F\u061Ctext", 64);
        assertEquals("oktext", cleaned);
    }
}
