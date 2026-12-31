package me.sunsetrqsv.antiseedcracker;

import me.sunsetrqsv.antiseedcracker.audit.BedrockDatapackGenerator;
import me.sunsetrqsv.antiseedcracker.config.PluginConfig;
import me.sunsetrqsv.antiseedcracker.config.PropertiesCoreConfig;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor;
import me.sunsetrqsv.antiseedcracker.packets.AntiEspInterceptor;
import me.sunsetrqsv.antiseedcracker.ui.ChatTheme;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.UUID;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

class DeepAuditHardeningTest {

    @Test
    void survivalAlteringProtectionsAreOptInByDefaultOnBukkitAndSponge(@TempDir Path tmp) throws Exception {
        try (var stream = getClass().getClassLoader().getResourceAsStream("config.yml")) {
            assertNotNull(stream, "Bundled config.yml must exist");
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(
                    new InputStreamReader(stream, StandardCharsets.UTF_8));
            PluginConfig cfg = new PluginConfig(yaml);

            // Gameplay/world-altering protections MUST be opt-in (false) so drop-in install never breaks survival
            assertFalse(cfg.isEndSpikesEnabled(), "end_spikes must be opt-in by default");
            assertFalse(cfg.isEndCitiesEnabled(), "end_cities must be opt-in by default");
            assertFalse(cfg.isEyeOfEnderEnabled(), "eye_of_ender_protection must be opt-in by default");
            assertFalse(cfg.isTreasureMapProtectionEnabled(), "treasure_map_protection must be opt-in by default");
            assertFalse(cfg.isSlimeChunkObfuscationEnabled(), "slime_chunk_obfuscation must be opt-in by default");

            // Zero-impact packet/command/RNG protections MUST remain ON by default
            assertTrue(cfg.isStealthMode());
            assertTrue(cfg.isInterceptLogin());
            assertTrue(cfg.isInterceptRespawn());
            assertTrue(cfg.isEnchantmentRngEnabled());
            assertTrue(cfg.isLootRngEnabled());
            assertTrue(cfg.isSpoofGlobalSounds());
            assertTrue(cfg.isSpoofDistantThunder());
            assertTrue(cfg.isAntiEspEnabled());
            assertTrue(cfg.isStructureReconMonitorEnabled());
        }

        // Empty fallback PluginConfig must match safe opt-in defaults
        PluginConfig fallback = new PluginConfig(new YamlConfiguration());
        assertFalse(fallback.isEndSpikesEnabled());
        assertFalse(fallback.isEndCitiesEnabled());
        assertFalse(fallback.isEyeOfEnderEnabled());
        assertFalse(fallback.isTreasureMapProtectionEnabled());

        // Sponge PropertiesCoreConfig must also default treasure_map_protection.enabled to false
        PropertiesCoreConfig spongeCfg = new PropertiesCoreConfig(tmp.resolve("antiseedcracker.properties"), null);
        assertFalse(spongeCfg.isTreasureMapProtectionEnabled(),
                "Sponge treasure_map_protection.enabled must be opt-in (false) by default");
    }

    @Test
    void antiEspEntityIdOwnershipDoesNotDeleteReusedIdOfNewPlayer() {
        AntiEspInterceptor interceptor = new AntiEspInterceptor(null);
        UUID playerA = UUID.randomUUID();
        UUID playerB = UUID.randomUUID();

        interceptor.registerPlayerEntityId(playerA, 101);
        assertTrue(interceptor.isTrackedPlayerEntityId(101));

        // Entity ID 101 gets reused by playerB before playerA disconnect cleanup runs
        interceptor.registerPlayerEntityId(playerB, 101);
        interceptor.removePlayer(playerA);

        assertTrue(interceptor.isTrackedPlayerEntityId(101),
                "Removing playerA must not evict entity ID 101 now owned by playerB");

        interceptor.removePlayer(playerB);
        assertFalse(interceptor.isTrackedPlayerEntityId(101),
                "Removing current owner playerB must evict entity ID 101");
    }

    @Test
    void antiEspSkipsPlayerScrubbingWhenSelfEntityIdIsUnknown() {
        assertTrue(AntiEspInterceptor.shouldSkipScrubForTarget(-1, 101, true),
                "Unknown selfId must not scrub tracked player entities");
        assertTrue(AntiEspInterceptor.shouldSkipScrubForTarget(0, 101, true),
                "Non-positive selfId must not scrub tracked player entities");
        assertTrue(AntiEspInterceptor.shouldSkipScrubForTarget(101, 101, true),
                "Self entity must never be scrubbed");
        assertFalse(AntiEspInterceptor.shouldSkipScrubForTarget(200, 101, true),
                "Confirmed other player entity should be scrubbed");
        assertFalse(AntiEspInterceptor.shouldSkipScrubForTarget(-1, 555, false),
                "Non-player entities (items/mobs) can still be scrubbed when selfId is unknown");
    }

    @Test
    void structureReconInteractionMustBeNearRecentStructureVisit() {
        long now = 1_000_000L;
        StructureReconMonitor.VisitSample recent = new StructureReconMonitor.VisitSample(
                now - 30_000L, "desert_pyramid", 100, 200, 8.0, 8.0, 4.0);

        assertTrue(StructureReconMonitor.isWithinStructureInteractionRange(recent, 120, 210, now),
                "Interaction 22 blocks from recent structure visit should count");
        assertFalse(StructureReconMonitor.isWithinStructureInteractionRange(recent, 10_000, 200, now),
                "Breaking blocks 10,000 blocks away must NOT count as structure looting");
        assertFalse(StructureReconMonitor.isWithinStructureInteractionRange(recent, 105, 205, now + 400_000L),
                "Interaction >5 minutes after structure visit must NOT count");
        assertFalse(StructureReconMonitor.isWithinStructureInteractionRange(null, 100, 200, now),
                "Null lastVisit must NOT count");
    }

    @Test
    void chatThemeParseUserTextHandlesLegacyCodesCombinedWithAngleBrackets() {
        Component legacyWithBrackets = ChatTheme.parseUserText("&cUsage: /seed <arg>");
        String plain = PlainTextComponentSerializer.plainText().serialize(legacyWithBrackets);
        assertEquals("Usage: /seed <arg>", plain, "Legacy &c must be parsed even when <arg> is present");
        assertFalse(plain.contains("&c"), "Raw &c code must not leak into output");

        Component miniWithAmpersand = ChatTheme.parseUserText("<red>Click & enjoy</red>");
        String miniPlain = PlainTextComponentSerializer.plainText().serialize(miniWithAmpersand);
        assertEquals("Click & enjoy", miniPlain);
        assertEquals(NamedTextColor.RED, miniWithAmpersand.color());
    }

    @Test
    void bedrockDatapackReadmeAndMetadataAreHonestAndHypeFree(@TempDir Path tmp) throws Exception {
        BedrockDatapackGenerator.GenerationResult res =
                BedrockDatapackGenerator.generateForWorld(tmp.resolve("world"), "26.4.1");

        assertEquals(res.overworldRandomName(), res.netherFloorRandomName(),
                "MC 26.3+ shares bedrock_floor.json across Overworld and Nether; do not fabricate an unused salt");

        try (ZipFile zip = new ZipFile(res.outputPath().toFile(), StandardCharsets.UTF_8)) {
            String mcmeta = new String(zip.getInputStream(zip.getEntry("pack.mcmeta")).readAllBytes(), StandardCharsets.UTF_8);
            String readme = new String(zip.getInputStream(zip.getEntry("README.txt")).readAllBytes(), StandardCharsets.UTF_8);

            assertFalse(mcmeta.toLowerCase().contains("cryptographic"),
                    "pack.mcmeta description should be plain and hype-free");
            assertFalse(readme.contains("asc:nether_floor_"),
                    "README.txt must not advertise an unused nether_floor random_name");
        }
    }
}
