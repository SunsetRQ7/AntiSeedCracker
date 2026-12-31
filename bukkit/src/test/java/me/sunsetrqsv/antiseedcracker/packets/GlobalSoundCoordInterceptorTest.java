package me.sunsetrqsv.antiseedcracker.packets;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class GlobalSoundCoordInterceptorTest {

    @Test
    void identifiesAllThreeGlobalCoordEffectIds() {
        assertTrue(GlobalSoundCoordInterceptor.isGlobalCoordEffect(GlobalSoundCoordInterceptor.EFFECT_WITHER_SPAWN));
        assertTrue(GlobalSoundCoordInterceptor.isGlobalCoordEffect(GlobalSoundCoordInterceptor.EFFECT_ENDER_DRAGON_DEATH));
        assertTrue(GlobalSoundCoordInterceptor.isGlobalCoordEffect(GlobalSoundCoordInterceptor.EFFECT_END_PORTAL_OPEN));

        assertFalse(GlobalSoundCoordInterceptor.isGlobalCoordEffect(1000));
        assertFalse(GlobalSoundCoordInterceptor.isGlobalCoordEffect(2000));
    }

    @Test
    void identifiesThunderSoundKeysWithOrWithoutNamespace() {
        assertTrue(GlobalSoundCoordInterceptor.isThunderSoundKey("entity.lightning_bolt.thunder"));
        assertTrue(GlobalSoundCoordInterceptor.isThunderSoundKey("minecraft:entity.lightning_bolt.thunder"));
        assertTrue(GlobalSoundCoordInterceptor.isThunderSoundKey("minecraft:entity.lightning.thunder"));
        assertTrue(GlobalSoundCoordInterceptor.isThunderSoundKey("minecraft:item.trident.thunder"));

        assertFalse(GlobalSoundCoordInterceptor.isThunderSoundKey("minecraft:entity.lightning_bolt.impact"));
        assertFalse(GlobalSoundCoordInterceptor.isThunderSoundKey("minecraft:block.note_block.harp"));
        assertFalse(GlobalSoundCoordInterceptor.isThunderSoundKey(null));
    }

    @Test
    void horizontalDistanceCheckRespectsThreshold() {
        assertFalse(GlobalSoundCoordInterceptor.exceedsHorizontalDistance(0, 0, 128, 0, 128));
        assertTrue(GlobalSoundCoordInterceptor.exceedsHorizontalDistance(0, 0, 129, 0, 128));
        assertTrue(GlobalSoundCoordInterceptor.exceedsHorizontalDistance(10000, -5000, 0, 0, 128));
    }

    @Test
    void masksDistantRaidHornWhilePreservingLocalVillageAudibility() {
        assertTrue(GlobalSoundCoordInterceptor.shouldSpoofDistantThunder(
                "minecraft:event.raid.horn", 5000.0, 5000.0, 0.0, 0.0, 128));
        assertFalse(GlobalSoundCoordInterceptor.shouldSpoofDistantThunder(
                "minecraft:event.raid.horn", 64.0, 64.0, 0.0, 0.0, 128));
    }

    @Test
    void clampsExtremeCoordinatesBelowFixedPointOverflow() {
        assertEquals(30_000_000, GlobalSoundCoordInterceptor.clampCoord(500_000_000));
        assertEquals(-30_000_000, GlobalSoundCoordInterceptor.clampCoord(-500_000_000));
        assertEquals(1234, GlobalSoundCoordInterceptor.clampCoord(1234));
    }
}
