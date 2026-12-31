package me.sunsetrqsv.antiseedcracker.audit;

import me.sunsetrqsv.antiseedcracker.config.PropertiesCoreConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

final class SpongeConfigAndAuditParityTest {

    @TempDir
    Path tempDir;

    @Test
    void spongeDefaultsMatchBukkitSafeSurvivalDefaults() {
        PropertiesCoreConfig cfg = new PropertiesCoreConfig(
                tempDir.resolve("antiseedcracker.properties"),
                Logger.getLogger("test"));

        assertFalse(cfg.isTreasureMapScrubMapPixels(),
                "scrub_map_pixels must default to false on Sponge so survival explorer maps are not wiped blank");
        assertEquals(128, cfg.getThunderMaxUnspoofedDistance(),
                "thunder_max_unspoofed_distance should match Bukkit default (128)");
    }

    @Test
    void spongeAuditorHandlesLongMinValueWithoutOverflow() {
        assertFalse(SpongeWorldAuditor.isWeakLevelSeed(Long.toString(Long.MIN_VALUE)),
                "Long.MIN_VALUE is a full 64-bit seed and must not be flagged as weak due to Math.abs overflow");
        assertTrue(SpongeWorldAuditor.isWeakLevelSeed("12345"),
                "Small numeric seeds should still be flagged as weak");
        assertTrue(SpongeWorldAuditor.isWeakLevelSeed("my-cool-seed"),
                "String seeds should still be flagged as weak");
    }

    @Test
    void spongeAuditorResolvesCustomLevelNameFromServerProperties() throws IOException {
        Files.writeString(tempDir.resolve("server.properties"), "level-name=survival_smp\nlevel-seed=\n");
        assertEquals("survival_smp", SpongeWorldAuditor.resolveLevelName(tempDir));
    }
}
