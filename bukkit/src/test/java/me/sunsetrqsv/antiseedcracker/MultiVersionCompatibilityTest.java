package me.sunsetrqsv.antiseedcracker;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import me.sunsetrqsv.antiseedcracker.audit.BedrockDatapackGenerator;
import me.sunsetrqsv.antiseedcracker.audit.WorldConfigAuditor;
import me.sunsetrqsv.antiseedcracker.packets.AntiEspInterceptor;
import me.sunsetrqsv.antiseedcracker.packets.EnchantmentPacketInterceptor;
import me.sunsetrqsv.antiseedcracker.packets.MapSeedInterceptor;
import me.sunsetrqsv.antiseedcracker.seed.SeedManager;
import me.sunsetrqsv.antiseedcracker.util.McVersionUtil;
import me.sunsetrqsv.antiseedcracker.util.WorldMatcher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.spec.AlgorithmParameterSpec;
import java.util.List;
import java.util.UUID;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

final class MultiVersionCompatibilityTest {

    @Test
    void pureJava21HkdfSha512MatchesJdk25KdfBitForBit() throws Exception {
        byte[] ikm = "AntiSeedCracker-IKM-32-Byte-Test-Seed!".getBytes(StandardCharsets.UTF_8);
        byte[] salt = "AntiSeedCracker-Salt-16B".getBytes(StandardCharsets.UTF_8);
        byte[] info = "asc-hkdf-v1:test-domain".getBytes(StandardCharsets.UTF_8);

        // Reflectively invoke JDK 25 javax.crypto.KDF if running on Java 25+
        if (Runtime.version().feature() >= 25) {
            Class<?> kdfClass = Class.forName("javax.crypto.KDF");
            Class<?> hkdfSpecClass = Class.forName("javax.crypto.spec.HKDFParameterSpec");
            Method getInstance = kdfClass.getMethod("getInstance", String.class);
            Method ofExtract = hkdfSpecClass.getMethod("ofExtract");
            Method deriveData = kdfClass.getMethod("deriveData", AlgorithmParameterSpec.class);

            Object kdf = getInstance.invoke(null, "HKDF-SHA512");
            for (int len : new int[]{16, 32, 64, 96}) {
                byte[] pure = SeedManager.hkdfSha512(ikm, salt, info, len);

                Object builder = ofExtract.invoke(null);
                builder = builder.getClass().getMethod("addIKM", byte[].class).invoke(builder, (Object) ikm);
                builder = builder.getClass().getMethod("addSalt", byte[].class).invoke(builder, (Object) salt);
                Object spec = builder.getClass().getMethod("thenExpand", byte[].class, int.class)
                        .invoke(builder, info, len);
                byte[] jdk25 = (byte[]) deriveData.invoke(kdf, spec);

                assertArrayEquals(jdk25, pure, "HKDF-SHA512 mismatch at output length " + len);
            }
        } else {
            byte[] out = SeedManager.hkdfSha512(ikm, salt, info, 32);
            assertEquals(32, out.length);
        }
    }

    @Test
    void mcVersionUtilFeatureGatesSpan121Through2641() {
        assertFalse(McVersionUtil.hasNewWorldLayout("1.21.1"));
        assertFalse(McVersionUtil.hasNewWorldLayout("1.21.11"));
        assertTrue(McVersionUtil.hasNewWorldLayout("26.1.2"));
        assertTrue(McVersionUtil.hasNewWorldLayout("git-Paper-94 (MC: 26.4.1)"));

        assertFalse(McVersionUtil.hasMaterialRuleRegistry("1.21.11"));
        assertFalse(McVersionUtil.hasMaterialRuleRegistry("26.1.2"));
        assertTrue(McVersionUtil.hasMaterialRuleRegistry("26.3"));
        assertTrue(McVersionUtil.hasMaterialRuleRegistry("26.4.1"));

        assertFalse(McVersionUtil.hasAbandonedCamp("1.21.11"));
        assertFalse(McVersionUtil.hasAbandonedCamp("26.2"));
        assertTrue(McVersionUtil.hasAbandonedCamp("26.3"));

        assertFalse(McVersionUtil.hasMergedPaperConfig("26.3"));
        assertTrue(McVersionUtil.hasMergedPaperConfig("26.4.1"));

        assertFalse(McVersionUtil.usesMinMaxPackFormat("1.21.8"));
        assertTrue(McVersionUtil.usesMinMaxPackFormat("1.21.9"));
        assertTrue(McVersionUtil.usesMinMaxPackFormat("1.21.11"));
        assertTrue(McVersionUtil.usesMinMaxPackFormat("26.4.1"));
    }

    @Test
    void worldMatcherBridgesLegacyBukkitAnd261CanonicalKeys() {
        UUID uid = UUID.randomUUID();
        assertTrue(WorldMatcher.matches(List.of("world"), "minecraft:overworld", "minecraft:overworld", uid));
        assertTrue(WorldMatcher.matches(List.of("minecraft:overworld"), "world", "minecraft:overworld", uid));
        assertTrue(WorldMatcher.matches(List.of("world_the_end"), "world_the_end", "minecraft:the_end", uid));
        assertTrue(WorldMatcher.matches(List.of("minecraft:the_end"), "world_the_end", "minecraft:the_end", uid));
        assertTrue(WorldMatcher.matches(List.of("myserver:arena"), "arena", "myserver:arena", uid));
        assertTrue(WorldMatcher.matches(List.of(uid.toString()), "custom", "custom:dim", uid));
        assertTrue(WorldMatcher.matches(List.of("*"), "anything", "ns:any", uid));
        assertFalse(WorldMatcher.matches(List.of("world_the_end"), "world", "minecraft:overworld", uid));
    }

    @Test
    void seedManagerDimensionGroupKeyUnifiesVanillaAndCustomDimensions() {
        assertEquals("default", SeedManager.dimensionGroupKey("world"));
        assertEquals("default", SeedManager.dimensionGroupKey("world_nether"));
        assertEquals("default", SeedManager.dimensionGroupKey("world_the_end"));
        assertEquals("default", SeedManager.dimensionGroupKey("minecraft:overworld"));
        assertEquals("default", SeedManager.dimensionGroupKey("minecraft:the_nether"));
        assertEquals("default", SeedManager.dimensionGroupKey("minecraft:the_end"));
        assertEquals("myserver:arena", SeedManager.dimensionGroupKey("myserver:arena_nether"));
        assertEquals("resource", SeedManager.dimensionGroupKey("resource_the_end"));
    }

    @Test
    void protocolVersionIndexesAdaptFor1219AvatarAnd264Jukebox() {
        assertEquals(15, AntiEspInterceptor.playerAbsorptionIndex(ServerVersion.V_1_21));
        assertEquals(15, AntiEspInterceptor.playerAbsorptionIndex(ServerVersion.V_1_21_7));
        assertEquals(17, AntiEspInterceptor.playerAbsorptionIndex(ServerVersion.V_1_21_9));
        assertEquals(17, AntiEspInterceptor.playerAbsorptionIndex(ServerVersion.V_1_21_11));
        assertEquals(17, AntiEspInterceptor.playerAbsorptionIndex(ServerVersion.V_26_1));
        assertEquals(17, AntiEspInterceptor.playerAbsorptionIndex(ServerVersion.V_26_4));

        assertEquals(13, EnchantmentPacketInterceptor.enchantmentMenuTypeId(ServerVersion.V_1_21));
        assertEquals(13, EnchantmentPacketInterceptor.enchantmentMenuTypeId(ServerVersion.V_1_21_11));
        assertEquals(13, EnchantmentPacketInterceptor.enchantmentMenuTypeId(ServerVersion.V_26_1));
        assertEquals(13, EnchantmentPacketInterceptor.enchantmentMenuTypeId(ServerVersion.V_26_3));
        assertEquals(14, EnchantmentPacketInterceptor.enchantmentMenuTypeId(ServerVersion.V_26_4));
    }

    @Test
    void mapSeedInterceptorRecognizesAll16Distinct263ExplorerMaps() {
        List<String> expected = List.of(
                "ocean_monument_map", "woodland_mansion_map", "buried_trial_chambers_map",
                "jungle_pyramid_map", "swamp_hut_map", "desert_village_map",
                "plains_village_map", "savanna_village_map", "snowy_village_map",
                "taiga_village_map", "buried_treasure_map", "buried_ancient_city_map",
                "buried_mineshaft_map", "desert_pyramid_map", "abandoned_camp_map",
                "warm_ocean_ruins_map"
        );
        for (String key : expected) {
            assertTrue(MapSeedInterceptor.isDistinctExplorerMapKey(key), "Missing 26.3+ explorer map: " + key);
            assertTrue(MapSeedInterceptor.isDistinctExplorerMapKey("minecraft:" + key));
        }
        assertFalse(MapSeedInterceptor.isDistinctExplorerMapKey("filled_map"));
        assertFalse(MapSeedInterceptor.isDistinctExplorerMapKey("compass"));
    }

    @Test
    void bedrockDatapackGeneratorAdaptsSchemaBetween121And2641(@TempDir Path tmp) throws IOException {
        Path world264 = tmp.resolve("world264");
        BedrockDatapackGenerator.GenerationResult r264 =
                BedrockDatapackGenerator.generateForWorld(world264, "26.4.1");
        try (ZipFile zf = new ZipFile(r264.outputPath().toFile())) {
            String mcmeta = new String(zf.getInputStream(zf.getEntry("pack.mcmeta")).readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(mcmeta.contains("\"min_format\": 88"));
            var floorEntry = zf.getEntry("data/minecraft/worldgen/material_rule/bedrock_floor.json");
            var roofEntry = zf.getEntry("data/minecraft/worldgen/material_rule/bedrock_roof.json");
            assertNotNull(floorEntry, "26.3+ datapack must write bedrock_floor.json");
            assertNotNull(roofEntry, "26.3+ datapack must write bedrock_roof.json");
            String floorJson = new String(zf.getInputStream(floorEntry).readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(floorJson.contains("\"result_state\": \"minecraft:bedrock\""),
                    "26.3+ material_rule result_state must be string minecraft:bedrock");
        }

        Path world121 = tmp.resolve("world121");
        BedrockDatapackGenerator.GenerationResult r121 =
                BedrockDatapackGenerator.generateForWorld(world121, "1.21.8");
        try (ZipFile zf = new ZipFile(r121.outputPath().toFile())) {
            String mcmeta = new String(zf.getInputStream(zf.getEntry("pack.mcmeta")).readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(mcmeta.contains("\"pack_format\": 48"));
            assertNull(zf.getEntry("data/minecraft/worldgen/material_rule/bedrock_floor.json"),
                    "1.21.8 datapack must not emit 26.3+ material_rule files");
        }
    }

    @Test
    void worldConfigAuditorHandles121LegacyAnd2641DimensionLayouts(@TempDir Path tmp) throws IOException {
        Path root121 = tmp.resolve("paper121");
        Files.createDirectories(root121.resolve("config"));
        Files.createDirectories(root121.resolve("world_nether"));
        Files.writeString(root121.resolve("config/paper-world-defaults.yml"), """
                structure-seeds:
                  generate-random-seeds-for-all: true
                feature-seeds:
                  generate-random-seeds-for-all: true
                anticheat:
                  anti-xray:
                    enabled: true
                    engine-mode: 2
                """);
        Files.writeString(root121.resolve("world_nether/paper-world.yml"), """
                feature-seeds:
                  features:
                    minecraft:ore_quartz_nether: 123456789
                """);

        WorldConfigAuditor.AuditReport rep121 = WorldConfigAuditor.auditServerRoot(root121.toFile(), "1.21.11");
        assertFalse(rep121.paperDualRandomBugRisk(), "Paper #14587 must not trigger on 1.21.11");
        assertEquals(1, rep121.featureSeedsInWorldCount(), "Legacy world_nether/paper-world.yml must be scanned");

        Path root264 = tmp.resolve("paper264");
        Files.createDirectories(root264.resolve("config"));
        Files.createDirectories(root264.resolve("world/dimensions/custom/arena"));
        Files.writeString(root264.resolve("config/paper-world-defaults.yml"), """
                structure-seeds:
                  generate-random-seeds-for-all: true
                feature-seeds:
                  generate-random-seeds-for-all: true
                entities:
                  spawning:
                    slime-chunk-seed: 918273645546372819
                anticheat:
                  anti-xray:
                    enabled: true
                    engine-mode: 2
                """);
        Files.writeString(root264.resolve("world/dimensions/custom/arena/paper-world.yml"), """
                feature-seeds:
                  features:
                    minecraft:ore_diamond: 987654321
                    minecraft:ore_iron: 123456789
                """);

        WorldConfigAuditor.AuditReport rep264 = WorldConfigAuditor.auditServerRoot(root264.toFile(), "26.4.1");
        assertEquals(2, rep264.featureSeedsInWorldCount());
        assertFalse(rep264.paperDualRandomBugRisk());
        assertEquals("A+", rep264.grade());
    }
}
