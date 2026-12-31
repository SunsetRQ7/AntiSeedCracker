package me.sunsetrqsv.antiseedcracker;

import me.sunsetrqsv.antiseedcracker.audit.BedrockDatapackGenerator;
import me.sunsetrqsv.antiseedcracker.audit.SpongeWorldAuditor;
import me.sunsetrqsv.antiseedcracker.util.McVersionUtil;
import me.sunsetrqsv.antiseedcracker.util.McVersionUtil.ServerEraProfile;
import me.sunsetrqsv.antiseedcracker.util.McVersionUtil.WorldLayout;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

final class EraAdaptationAndSpongeAuditTest {

    @Test
    void detectProfileAdaptsAllProtocolAndWorldTraitsAcross121To2641() {
        ServerEraProfile p1211 = McVersionUtil.detectProfile("1.21.1");
        assertEquals(WorldLayout.LEGACY_DIM_DIRS, p1211.worldLayout());
        assertFalse(p1211.usesMaterialRuleRegistry());
        assertFalse(p1211.usesMinMaxPackFormat());
        assertFalse(p1211.hasNativeHashedSeedRemoval());
        assertEquals(15, p1211.playerAbsorptionIndex());
        assertEquals(13, p1211.enchantmentMenuTypeId());

        ServerEraProfile p12111 = McVersionUtil.detectProfile("1.21.11");
        assertEquals(WorldLayout.LEGACY_DIM_DIRS, p12111.worldLayout());
        assertFalse(p12111.usesMaterialRuleRegistry());
        assertTrue(p12111.usesMinMaxPackFormat());
        assertFalse(p12111.hasNativeHashedSeedRemoval());
        assertEquals(17, p12111.playerAbsorptionIndex());
        assertEquals(13, p12111.enchantmentMenuTypeId());

        ServerEraProfile p261 = McVersionUtil.detectProfile("26.1.2");
        assertEquals(WorldLayout.DIMENSIONS_NAMESPACE_DIRS, p261.worldLayout());
        assertFalse(p261.usesMaterialRuleRegistry());
        assertTrue(p261.usesMinMaxPackFormat());
        assertFalse(p261.hasNativeHashedSeedRemoval());
        assertEquals(17, p261.playerAbsorptionIndex());
        assertEquals(13, p261.enchantmentMenuTypeId());

        ServerEraProfile p263 = McVersionUtil.detectProfile("26.3");
        assertEquals(WorldLayout.DIMENSIONS_NAMESPACE_DIRS, p263.worldLayout());
        assertTrue(p263.usesMaterialRuleRegistry());
        assertFalse(p263.hasNativeHashedSeedRemoval());
        assertEquals(13, p263.enchantmentMenuTypeId());

        ServerEraProfile p2641 = McVersionUtil.detectProfile("git-Paper-94 (MC: 26.4.1)");
        assertEquals("26.4.1", p2641.normalizedVersion());
        assertEquals(WorldLayout.DIMENSIONS_NAMESPACE_DIRS, p2641.worldLayout());
        assertTrue(p2641.usesMaterialRuleRegistry());
        assertTrue(p2641.hasNativeHashedSeedRemoval());
        assertEquals(17, p2641.playerAbsorptionIndex());
        assertEquals(14, p2641.enchantmentMenuTypeId());
        assertTrue(p2641.summary().contains("26.4.1"));
    }

    @Test
    void bedrockDatapackResultReportsMaterialRuleActiveHonestly(@TempDir Path tmp) throws IOException {
        var r121 = BedrockDatapackGenerator.generateForWorld(tmp.resolve("w121"), "1.21.11");
        assertFalse(r121.materialRuleActive(), "MC 1.21.11 does not have material_rule registry");

        var r261 = BedrockDatapackGenerator.generateForWorld(tmp.resolve("w261"), "26.1.2");
        assertFalse(r261.materialRuleActive(), "MC 26.1.2 does not have material_rule registry");

        var r264 = BedrockDatapackGenerator.generateForWorld(tmp.resolve("w264"), "26.4.1");
        assertTrue(r264.materialRuleActive(), "MC 26.4.1 has material_rule registry");
    }

    @Test
    void spongeWorldAuditorInspectsSeedEntropyDatapacksAndWorldConfigs(@TempDir Path tmp) throws IOException {
        Path weakRoot = tmp.resolve("sponge121");
        Files.createDirectories(weakRoot.resolve("config/sponge/worlds/minecraft"));
        Files.writeString(weakRoot.resolve("server.properties"), "level-name=world\nlevel-seed=hello\n");
        Files.writeString(weakRoot.resolve("config/sponge/worlds/minecraft/overworld.conf"), "world {}\n");

        SpongeWorldAuditor.SpongeAuditReport rWeak = SpongeWorldAuditor.auditServerRoot(weakRoot, "1.21.11");
        assertTrue(rWeak.weakLevelSeed());
        assertFalse(rWeak.bedrockDatapackDetected());
        assertEquals(1, rWeak.spongeWorldConfigCount());
        assertEquals("C", rWeak.grade());

        Path strongRoot = tmp.resolve("sponge264");
        Files.createDirectories(strongRoot.resolve("config/sponge/worlds/minecraft"));
        Files.writeString(strongRoot.resolve("server.properties"), "level-name=world\nlevel-seed=847291048291048291\n");
        Files.writeString(strongRoot.resolve("config/sponge/worlds/minecraft/overworld.conf"), "world {}\n");
        Files.writeString(strongRoot.resolve("config/sponge/worlds/minecraft/the_nether.conf"), "world {}\n");
        BedrockDatapackGenerator.generateForWorld(strongRoot.resolve("world"), "26.4.1");

        SpongeWorldAuditor.SpongeAuditReport rStrong = SpongeWorldAuditor.auditServerRoot(strongRoot, "26.4.1");
        assertFalse(rStrong.weakLevelSeed());
        assertTrue(rStrong.bedrockDatapackDetected());
        assertEquals(2, rStrong.spongeWorldConfigCount());
        assertEquals("A", rStrong.grade());
    }
}
