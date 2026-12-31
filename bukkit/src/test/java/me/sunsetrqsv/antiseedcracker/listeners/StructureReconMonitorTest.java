package me.sunsetrqsv.antiseedcracker.listeners;

import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor.ReconEvaluation;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor.ReconTier;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor.VisitSample;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class StructureReconMonitorTest {

    @Test
    void structureBitWeightsMatchSeedCrackerXAndShannonTables() {
        assertEquals(9.0, StructureReconMonitor.liftableBitWeight("desert_pyramid"));
        assertEquals(9.0, StructureReconMonitor.liftableBitWeight("abandoned_camp"));
        assertEquals(8.0, StructureReconMonitor.liftableBitWeight("shipwreck"));
        assertEquals(0.0, StructureReconMonitor.liftableBitWeight("monument"));
        assertEquals(9.0, StructureReconMonitor.regularBitWeight("monument"));
        assertEquals(6.0, StructureReconMonitor.regularBitWeight("end_city"));
        assertTrue(StructureReconMonitor.shannonBitWeight("mansion") > 11.0);
        assertEquals(6, StructureReconMonitor.structureBitWeight(null));
    }

    @Test
    void canonicalStructureCategoryMergesVariants() {
        assertEquals("shipwreck", StructureReconMonitor.canonicalStructureCategory("shipwreck"));
        assertEquals("shipwreck", StructureReconMonitor.canonicalStructureCategory("shipwreck_beached"));
        assertEquals("village", StructureReconMonitor.canonicalStructureCategory("minecraft:village_plains"));
        assertEquals("village", StructureReconMonitor.canonicalStructureCategory("village_desert"));
        assertEquals("ocean_ruin", StructureReconMonitor.canonicalStructureCategory("ocean_ruin_warm"));
        assertEquals("monument", StructureReconMonitor.canonicalStructureCategory("ocean_monument"));
        assertEquals("unknown", StructureReconMonitor.canonicalStructureCategory(null));
    }

    @Test
    void pathStraightnessAndHeadingEntropySeparateHighwaysFromZigzags() {
        List<int[]> highway = List.of(
                new int[]{0, 0},
                new int[]{500, 10},
                new int[]{1000, -5},
                new int[]{1500, 5}
        );
        assertTrue(StructureReconMonitor.computePathStraightness(highway) > 0.99);
        assertEquals(0.0, StructureReconMonitor.computeNormalizedHeadingEntropy(highway), 1e-6);

        List<int[]> zigzag = List.of(
                new int[]{0, 0},
                new int[]{800, 200},
                new int[]{200, 900},
                new int[]{-500, 300},
                new int[]{100, -300}
        );
        assertTrue(StructureReconMonitor.computePathStraightness(zigzag) < 0.35);
        assertTrue(StructureReconMonitor.computeNormalizedHeadingEntropy(zigzag) > 0.85);
    }

    @Test
    void reconIntelligence20KeepsNormalSurvivalPlayersNormal() {
        long base = 1_700_000_000_000L;

        // 1. Elytra Highway: 3 Villages + 1 Pyramid + 1 Monument along Eastward line (19 min)
        List<VisitSample> highway = List.of(
                new VisitSample(base,             "village",        0,    0, 0, 0, 9.40),
                new VisitSample(base + 240_000L,  "village",     1000,   15, 0, 0, 9.40),
                new VisitSample(base + 480_000L,  "desert_pyramid", 2000, -10, 9, 9, 9.17),
                new VisitSample(base + 840_000L,  "monument",    3000,   20, 0, 9, 8.95),
                new VisitSample(base + 1_140_000L,"village",     4000,    0, 0, 0, 9.40)
        );
        ReconEvaluation highwayEval = StructureReconMonitor.evaluateVisits(highway, 0, 0);
        assertEquals(ReconTier.NORMAL, highwayEval.tier());
        assertTrue(highwayEval.score() < 45.0);

        // 2. Ocean Boating: 4 Shipwrecks straight line (single canonical type, 15 min) -> NORMAL
        List<VisitSample> boating = List.of(
                new VisitSample(base,            "shipwreck",    0,  0, 8, 8, 8.64),
                new VisitSample(base + 300_000L, "shipwreck",  600, 10, 8, 8, 8.64),
                new VisitSample(base + 600_000L, "shipwreck", 1200, -5, 8, 8, 8.64),
                new VisitSample(base + 900_000L, "shipwreck", 1800,  0, 8, 8, 8.64)
        );
        ReconEvaluation boatEval = StructureReconMonitor.evaluateVisits(boating, 1, 0);
        assertEquals(ReconTier.NORMAL, boatEval.tier());

        // 3. End City Raiding: 5 linear outer-island End Cities (18 min) -> NORMAL
        List<VisitSample> endRaid = List.of(
                new VisitSample(base,             "end_city", 1000,  0, 0, 6, 5.80),
                new VisitSample(base + 270_000L,  "end_city", 1500, 30, 0, 6, 5.80),
                new VisitSample(base + 540_000L,  "end_city", 2000, -20, 0, 6, 5.80),
                new VisitSample(base + 810_000L,  "end_city", 2500, 40, 0, 6, 5.80),
                new VisitSample(base + 1_080_000L,"end_city", 3000,  0, 0, 6, 5.80)
        );
        ReconEvaluation endEval = StructureReconMonitor.evaluateVisits(endRaid, 0, 1);
        assertEquals(ReconTier.NORMAL, endEval.tier());
    }

    @Test
    void reconIntelligence20FlagsMultiTypeSeedCrackerXHopperSuspicious() {
        long base = 1_700_000_000_000L;
        List<VisitSample> hopper = List.of(
                new VisitSample(base,            "desert_pyramid",    0,    0, 9, 9, 9.17),
                new VisitSample(base + 110_000L, "igloo",           800,  200, 9, 9, 9.17),
                new VisitSample(base + 230_000L, "swamp_hut",       200,  900, 9, 9, 9.17),
                new VisitSample(base + 380_000L, "jungle_pyramid", -500,  300, 9, 9, 9.17),
                new VisitSample(base + 550_000L, "pillager_outpost",100, -300, 9, 0, 9.17)
        );
        ReconEvaluation eval = StructureReconMonitor.evaluateVisits(hopper, 0, 0);
        assertEquals(ReconTier.SUSPICIOUS, eval.tier());
        assertEquals(5, eval.distinctTypes());
        assertTrue(eval.score() >= 85.0);
        assertTrue(eval.liftableBits() >= 45.0);
        assertTrue(eval.kinematicsFactor() >= 0.70);
    }

    @Test
    void cardinalAndDiagonalAngleDetectionMatchesHighways() {
        assertTrue(StructureReconMonitor.isCardinalOrDiagonalAngle(1000, 0));
        assertTrue(StructureReconMonitor.isCardinalOrDiagonalAngle(0, -1000));
        assertTrue(StructureReconMonitor.isCardinalOrDiagonalAngle(1000, 1000));
        assertTrue(StructureReconMonitor.isCardinalOrDiagonalAngle(-1000, 980));

        assertFalse(StructureReconMonitor.isCardinalOrDiagonalAngle(1000, 400));
        assertFalse(StructureReconMonitor.isCardinalOrDiagonalAngle(0, 0));
    }
}
