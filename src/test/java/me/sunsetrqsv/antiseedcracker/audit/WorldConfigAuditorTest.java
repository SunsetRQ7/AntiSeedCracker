package me.sunsetrqsv.antiseedcracker.audit;

import org.junit.jupiter.api.Test;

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
    void detectsWeak32BitStringLevelSeeds() {
        assertFalse(WorldConfigAuditor.isWeakStringLevelSeed(null));
        assertFalse(WorldConfigAuditor.isWeakStringLevelSeed(""));
        assertFalse(WorldConfigAuditor.isWeakStringLevelSeed("   "));
        assertFalse(WorldConfigAuditor.isWeakStringLevelSeed("8472910472910472910"));
        assertFalse(WorldConfigAuditor.isWeakStringLevelSeed("-9223372036854775808"));

        assertTrue(WorldConfigAuditor.isWeakStringLevelSeed("mycoolserver"));
        assertTrue(WorldConfigAuditor.isWeakStringLevelSeed("12345abc"));
    }

    @Test
    void generateRandomSpigotSaltsCoversAll21VanillaSalts() {
        List<String> salts = WorldConfigAuditor.generateRandomSpigotSalts();
        assertEquals(21, salts.size());
        assertTrue(salts.stream().anyMatch(s -> s.trim().startsWith("seed-village:")));
        assertTrue(salts.stream().anyMatch(s -> s.trim().startsWith("seed-stronghold:")));
        assertTrue(salts.stream().anyMatch(s -> s.trim().startsWith("seed-trialchambers:")));
    }

    @Test
    void auditReportGradesMatchHardeningPostureAndEdgeCases() {
        var unknown = new WorldConfigAuditor.AuditReport(
                false, 21, 0, List.of(), false, false, false, false, 1, false, false);
        assertEquals("UNKNOWN", unknown.grade());

        var aPlus = new WorldConfigAuditor.AuditReport(
                true, 21, 21, List.of(), true, false, true, true, 3, false, false);
        assertEquals("A+", aPlus.grade());

        // Paper 26.4 dual-randomizer bug #14587 caps grade at A until resolved.
        var dualBugRisk = new WorldConfigAuditor.AuditReport(
                false, 21, 0, List.of(), true, true, true, true, 2, true, false);
        assertTrue(dualBugRisk.structuresHardened());
        assertEquals("A", dualBugRisk.grade());

        // 32-bit string level-seed also caps grade at A.
        var weakSeed = new WorldConfigAuditor.AuditReport(
                true, 21, 21, List.of(), true, false, true, true, 2, false, true);
        assertEquals("A", weakSeed.grade());

        var b = new WorldConfigAuditor.AuditReport(
                true, 21, 16, List.of("seed-village"), true, false, false, false, 1, false, false);
        assertEquals("B", b.grade());

        var c = new WorldConfigAuditor.AuditReport(
                true, 21, 2, List.of("seed-village"), true, false, false, false, 1, false, false);
        assertEquals("C", c.grade());

        var d = new WorldConfigAuditor.AuditReport(
                true, 21, 0, List.of("seed-village"), true, false, false, false, 1, false, false);
        assertEquals("D", d.grade());
    }
}
