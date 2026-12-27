package me.sunsetrqsv.antiseedcracker.listeners;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class StructureReconMonitorTest {

    @Test
    void structureBitWeightsPrioritizeHighInformationGridStructures() {
        assertEquals(9, StructureReconMonitor.structureBitWeight("swamp_hut"));
        assertEquals(9, StructureReconMonitor.structureBitWeight("desert_pyramid"));
        assertEquals(9, StructureReconMonitor.structureBitWeight("abandoned_camp"));
        assertEquals(9, StructureReconMonitor.structureBitWeight("trial_chambers"));
        assertEquals(8, StructureReconMonitor.structureBitWeight("shipwreck"));
        assertEquals(6, StructureReconMonitor.structureBitWeight("buried_treasure"));
        assertEquals(6, StructureReconMonitor.structureBitWeight(null));
    }

    @Test
    void canonicalStructureCategoryMergesShipwreckVariants() {
        assertEquals("shipwreck", StructureReconMonitor.canonicalStructureCategory("shipwreck"));
        assertEquals("shipwreck", StructureReconMonitor.canonicalStructureCategory("shipwreck_beached"));
        assertEquals("monument", StructureReconMonitor.canonicalStructureCategory("monument"));
        assertEquals("unknown", StructureReconMonitor.canonicalStructureCategory(null));
    }

    @Test
    void pathStraightnessDistinguishesHighwaysFromStructureHopping() {
        // Straight East highway flight -> straightness == 1.0
        List<int[]> highway = List.of(
                new int[]{0, 0},
                new int[]{500, 0},
                new int[]{1000, 0},
                new int[]{1500, 0}
        );
        assertEquals(1.0, StructureReconMonitor.computePathStraightness(highway), 1e-6);

        // Zigzag structure-hopping loop -> low straightness
        List<int[]> zigzag = List.of(
                new int[]{0, 0},
                new int[]{500, 500},
                new int[]{0, 1000},
                new int[]{500, 0},
                new int[]{100, 100}
        );
        assertTrue(StructureReconMonitor.computePathStraightness(zigzag) < 0.35);
    }

    @Test
    void cardinalAndDiagonalAngleDetectionMatchesHighways() {
        assertTrue(StructureReconMonitor.isCardinalOrDiagonalAngle(1000, 0));     // East (0 deg)
        assertTrue(StructureReconMonitor.isCardinalOrDiagonalAngle(0, -1000));    // North (-90 deg)
        assertTrue(StructureReconMonitor.isCardinalOrDiagonalAngle(1000, 1000));  // SE (45 deg)
        assertTrue(StructureReconMonitor.isCardinalOrDiagonalAngle(-1000, 980));  // NW (~135 deg, within 5 deg)

        assertFalse(StructureReconMonitor.isCardinalOrDiagonalAngle(1000, 400));  // ~21.8 deg (off-axis)
        assertFalse(StructureReconMonitor.isCardinalOrDiagonalAngle(0, 0));       // zero vector
    }
}
