package me.sunsetrqsv.antiseedcracker.security;

import me.sunsetrqsv.antiseedcracker.listeners.PlayerSessionListener;
import me.sunsetrqsv.antiseedcracker.packets.MapSeedInterceptor;
import me.sunsetrqsv.antiseedcracker.seed.SeedManager;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TranslatableComponent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

final class StealthAntiOracleTest {

    @Test
    void fakeLocateCoordsHaveUniformMod16Distribution() {
        SeedManager sm = new SeedManager();
        UUID worldUid = UUID.randomUUID();
        int[] xBins = new int[16];
        int[] zBins = new int[16];
        int samples = 4096;

        for (int i = 0; i < samples; i++) {
            int px = (i % 64) * 2048 - 65536;
            int pz = (i / 64) * 2048 - 65536;
            int[] xz = sm.deriveDeterministicFakeStructure(worldUid, "village", px, pz, 500, 2000);
            xBins[Math.floorMod(xz[0], 16)]++;
            zBins[Math.floorMod(xz[1], 16)]++;
        }

        double expected = samples / 16.0;
        double chi2X = 0.0;
        double chi2Z = 0.0;
        for (int b = 0; b < 16; b++) {
            assertTrue(xBins[b] > 0, "Empty mod-16 X bin " + b + " indicates quantization leak");
            assertTrue(zBins[b] > 0, "Empty mod-16 Z bin " + b + " indicates quantization leak");
            chi2X += Math.pow(xBins[b] - expected, 2) / expected;
            chi2Z += Math.pow(zBins[b] - expected, 2) / expected;
        }
        // df = 15, p = 0.0001 critical value is ~44.3
        assertTrue(chi2X < 45.0, "mod-16 X chi-square too high: " + chi2X);
        assertTrue(chi2Z < 45.0, "mod-16 Z chi-square too high: " + chi2Z);
    }

    @Test
    void fakeStrongholdAndLocatePersistAcrossRelogsAndRestarts(@TempDir Path tempDir) {
        Logger log = Logger.getLogger("StealthAntiOracleTest");
        SeedManager boot1 = new SeedManager(tempDir.toFile(), log);
        SeedManager boot2 = new SeedManager(tempDir.toFile(), log);

        UUID worldUid = UUID.fromString("11111111-2222-3333-4444-555555555555");
        UUID player = UUID.randomUUID();

        int[] sh1 = boot1.deriveDeterministicFakeStronghold(worldUid, 1234, -5678, -64, 320, 1408, 2688);
        int[] loc1 = boot1.deriveDeterministicFakeStructure(worldUid, "mansion", 1234, -5678, 500, 2000);

        // Simulate disconnect / relog
        boot1.removePlayer(player);

        int[] sh2 = boot2.deriveDeterministicFakeStronghold(worldUid, 1234, -5678, -64, 320, 1408, 2688);
        int[] loc2 = boot2.deriveDeterministicFakeStructure(worldUid, "mansion", 1234, -5678, 500, 2000);

        assertArrayEquals(sh1, sh2, "Fake stronghold must persist identically across relogs and restarts");
        assertArrayEquals(loc1, loc2, "Fake /locate coordinates must persist identically across relogs and restarts");
    }

    @Test
    void fakeStrongholdsDoNotClusterAroundOrigin() {
        SeedManager sm = new SeedManager();
        UUID worldUid = UUID.randomUUID();

        int[] farA = sm.deriveDeterministicFakeStronghold(worldUid, 50_000, -80_000, -64, 320, 1408, 2688);
        double distA = Math.hypot(farA[0] - 50_000, farA[2] - (-80_000));
        assertTrue(distA < 10_000.0, "Fake stronghold snapped away from player region: dist=" + distA);
        assertTrue(Math.hypot(farA[0], farA[2]) > 50_000.0, "Fake stronghold clustered near (0,0)");

        int[] farB = sm.deriveDeterministicFakeStronghold(worldUid, -120_000, 90_000, -64, 320, 1408, 2688);
        double distB = Math.hypot(farB[0] - (-120_000), farB[2] - 90_000);
        assertTrue(distB < 10_000.0, "Fake stronghold snapped away from player region: dist=" + distB);
    }

    @Test
    void locateParserRejectsBareAndIncompleteSyntax() {
        assertNull(PlayerSessionListener.parseLocateQuery("locate"));
        assertNull(PlayerSessionListener.parseLocateQuery("/locate"));
        assertNull(PlayerSessionListener.parseLocateQuery("locate structure"));
        assertNull(PlayerSessionListener.parseLocateQuery("locate biome"));
        assertNull(PlayerSessionListener.parseLocateQuery("locate poi"));
        assertNull(PlayerSessionListener.parseLocateQuery("locatebiome"));
        assertNull(PlayerSessionListener.parseLocateQuery("locate bogus foo"));

        var q1 = PlayerSessionListener.parseLocateQuery("locate structure stronghold");
        assertNotNull(q1);
        assertEquals("structure", q1.kind());
        assertEquals("minecraft:stronghold", q1.target());

        var q2 = PlayerSessionListener.parseLocateQuery("locate biome minecraft:plains");
        assertNotNull(q2);
        assertEquals("biome", q2.kind());
        assertEquals("minecraft:plains", q2.target());

        var q3 = PlayerSessionListener.parseLocateQuery("locate poi #minecraft:acquirable_job_site");
        assertNotNull(q3);
        assertEquals("poi", q3.kind());
        assertEquals("#minecraft:acquirable_job_site", q3.target());

        var q4 = PlayerSessionListener.parseLocateQuery("locatebiome badlands");
        assertNotNull(q4);
        assertEquals("biome", q4.kind());
        assertEquals("minecraft:badlands", q4.target());
    }

    @Test
    void vanillaLocateMessageUsesTranslatableKeyWithoutApproximately() {
        var query = new PlayerSessionListener.LocateQuery("structure", "minecraft:stronghold");
        Component msg = PlayerSessionListener.buildVanillaLocateSuccessComponent(query, 1423, -891, 1679);

        assertInstanceOf(TranslatableComponent.class, msg);
        TranslatableComponent tc = (TranslatableComponent) msg;
        assertEquals("commands.locate.structure.success", tc.key());
        assertEquals(3, tc.arguments().size());
        assertNotNull(tc.arguments().get(1).asComponent().clickEvent());
        assertNotNull(tc.arguments().get(1).asComponent().hoverEvent());

        var biomeQuery = new PlayerSessionListener.LocateQuery("biome", "minecraft:plains");
        assertEquals("commands.locate.biome.success",
                ((TranslatableComponent) PlayerSessionListener.buildVanillaLocateSuccessComponent(biomeQuery, 10, 20, 30)).key());

        var poiQuery = new PlayerSessionListener.LocateQuery("poi", "minecraft:home");
        assertEquals("commands.locate.poi.success",
                ((TranslatableComponent) PlayerSessionListener.buildVanillaLocateSuccessComponent(poiQuery, 10, 20, 30)).key());
    }

    @Test
    void mapScrubberAnchorsToMacroCellAtFarCoordinates() {
        long salt = 0x123456789ABCDEF0L;
        double origX = 50_008.0;
        double origZ = -60_008.0;
        double fakeX = MapSeedInterceptor.fakeWorldCoord(salt, 17, "minecraft:mansion", origX, origZ, false);
        double fakeZ = MapSeedInterceptor.fakeWorldCoord(salt, 17, "minecraft:mansion", origX, origZ, true);

        assertTrue(fakeX >= 49_152.0 && fakeX < 53_248.0, "fakeX left macro-cell: " + fakeX);
        assertTrue(fakeZ >= -61_440.0 && fakeZ < -57_344.0, "fakeZ left macro-cell: " + fakeZ);
        assertNotEquals(origX, fakeX, "fakeX must not collide with origX");
        assertNotEquals(origZ, fakeZ, "fakeZ must not collide with origZ");
    }

    @Test
    void enchantmentProbeIsReliableAcrossManySalts() {
        for (int i = 0; i < 100; i++) {
            SeedManager sm = new SeedManager();
            var res = ProtectionVerifier.probeEnchantmentRng(true, true, true, true, sm);
            assertEquals(ProtectionVerifier.Status.PASS, res.status(),
                    "3-sample enchantment probe failed unexpectedly on iteration " + i + ": " + res.summary());
        }
    }
}
