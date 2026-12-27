package me.sunsetrqsv.antiseedcracker.seed;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

final class SeedManagerTest {

    @Test
    void nullUuidCallsAreFailSafeAndDoNotTrack() {
        SeedManager sm = new SeedManager();
        assertDoesNotThrow(() -> sm.assignSeed(null));
        assertDoesNotThrow(() -> sm.getOrCreateFakeSeed(null));
        assertDoesNotThrow(() -> sm.getOrCreateFakeSeed(null, true));
        assertDoesNotThrow(() -> sm.getOrCreateFakeSeed(null, true, "world"));
        assertDoesNotThrow(() -> sm.rotateSeed(null));
        assertDoesNotThrow(() -> sm.removePlayer(null));
        assertNull(sm.getFakeStronghold(null));
        assertEquals(32, sm.getFakeStrongholdY(null, 32));
        assertFalse(sm.hasFakeStronghold(null));
        assertEquals(0, sm.trackedCount());
    }

    @Test
    void stealthModeReturnsStableSeedAcrossPlayers() {
        SeedManager sm = new SeedManager();
        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();

        long s1 = sm.getOrCreateFakeSeed(p1, true);
        long s2 = sm.getOrCreateFakeSeed(p2, true);
        assertEquals(s1, s2);
        assertEquals(0, sm.trackedCount());
    }

    @Test
    void dimensionGroupKeepsVanillaTripletsIdenticalAndSeparatesMultiverseWorlds(@TempDir Path tempDir) {
        Logger logger = Logger.getLogger("SeedManagerTest");
        SeedManager firstBoot = new SeedManager(tempDir.toFile(), logger);
        SeedManager secondBoot = new SeedManager(tempDir.toFile(), logger);

        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();

        long overworld = firstBoot.getOrCreateFakeSeed(p1, true, "world");
        long nether    = firstBoot.getOrCreateFakeSeed(p2, true, "world_nether");
        long end       = firstBoot.getOrCreateFakeSeed(p1, true, "world_the_end");
        long resource  = firstBoot.getOrCreateFakeSeed(p1, true, "resource");

        assertEquals(overworld, nether, "Vanilla overworld and nether must share hashedSeed");
        assertEquals(overworld, end, "Vanilla overworld and end must share hashedSeed");
        assertNotEquals(overworld, resource, "Independent Multiverse worlds must have distinct hashedSeeds");

        // Must survive server restart identically.
        assertEquals(overworld, secondBoot.getOrCreateFakeSeed(p1, true, "world"));
        assertEquals(resource, secondBoot.getOrCreateFakeSeed(p1, true, "resource"));
    }

    @Test
    void persistentSecretKeyKeepsStealthSeedStableAcrossRestarts(@TempDir Path tempDir) throws Exception {
        Logger logger = Logger.getLogger("SeedManagerTest");
        SeedManager firstBoot = new SeedManager(tempDir.toFile(), logger);
        SeedManager secondBoot = new SeedManager(tempDir.toFile(), logger);

        UUID player = UUID.randomUUID();
        assertTrue(Files.isRegularFile(tempDir.resolve("secret.key")));
        assertEquals(32, Files.size(tempDir.resolve("secret.key")));
        assertEquals(firstBoot.getSessionSalt(), secondBoot.getSessionSalt());
        assertEquals(firstBoot.getOrCreateFakeSeed(player, true),
                secondBoot.getOrCreateFakeSeed(player, true));
    }

    @Test
    void perPlayerSeedLifecycleAndCleanup() {
        SeedManager sm = new SeedManager();
        UUID id = UUID.randomUUID();

        long first = sm.getOrCreateFakeSeed(id, false);
        assertEquals(first, sm.getOrCreateFakeSeed(id, false));
        assertEquals(1, sm.trackedCount());

        sm.rotateSeed(id);
        assertEquals(1, sm.trackedCount());

        sm.removePlayer(id);
        assertEquals(0, sm.trackedCount());
    }

    @Test
    void sessionSaltIsConsistentWithinInstance() {
        SeedManager sm = new SeedManager();
        assertEquals(sm.getSessionSalt(), sm.getSessionSalt());
    }

    @Test
    void assignFakeStrongholdAroundRespectsDistanceAndYBounds() {
        SeedManager sm = new SeedManager();
        UUID id = UUID.randomUUID();
        int[] xz = sm.assignFakeStrongholdAround(id, 100, -200, -64, 320, 1408, 2688);

        assertTrue(sm.hasFakeStronghold(id));
        assertArrayEquals(xz, sm.getFakeStronghold(id));

        double dist = Math.hypot(xz[0] - 100, xz[1] - (-200));
        assertTrue(dist >= 1406.0 && dist <= 2690.0, "Distance out of bounds: " + dist);

        int y = sm.getFakeStrongholdY(id, 0);
        assertTrue(y >= -56 && y < 16, "Fake stronghold Y out of expected range: " + y);
    }
}
