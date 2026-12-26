package me.sunsetrqsv.antiseedcracker.packets;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MapSeedInterceptorTest {

    @Test
    void fakeCoordinateIsDeterministicPerSaltAndChangesAcrossSalts() {
        byte a1 = MapSeedInterceptor.fakeCoordinate(123456789L, 42, "minecraft:target_x", (byte) 10, (byte) -20, false);
        byte a2 = MapSeedInterceptor.fakeCoordinate(123456789L, 42, "minecraft:target_x", (byte) 10, (byte) -20, false);
        assertEquals(a1, a2);

        boolean anyDiff = false;
        for (long salt = 1; salt <= 20; salt++) {
            byte b = MapSeedInterceptor.fakeCoordinate(salt * 999983L, 42, "minecraft:target_x", (byte) 10, (byte) -20, false);
            if (b != a1) {
                anyDiff = true;
                break;
            }
        }
        assertTrue(anyDiff, "Different session salts must produce different scrambled map coordinates");
    }

    @Test
    void fakeWorldCoordIsDeterministicAndChunkAlignedWithinBounds() {
        double x1 = MapSeedInterceptor.fakeWorldCoord(987654321L, 7, "minecraft:mansion", 1500.0, -2300.0, false);
        double x2 = MapSeedInterceptor.fakeWorldCoord(987654321L, 7, "minecraft:mansion", 1500.0, -2300.0, false);
        assertEquals(x1, x2);
        assertTrue(x1 >= -4096.0 && x1 <= 4096.0, "Fake world coord out of bounds: " + x1);
        assertEquals(8.0, Math.floorMod((long) x1, 16L), "Fake world coord should sit at chunk center (+8)");
    }
}
