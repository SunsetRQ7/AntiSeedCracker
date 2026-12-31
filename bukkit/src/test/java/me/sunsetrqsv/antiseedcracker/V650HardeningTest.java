package me.sunsetrqsv.antiseedcracker;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.PacketEventsAPI;
import com.github.retrooper.packetevents.injector.ChannelInjector;
import com.github.retrooper.packetevents.manager.player.PlayerManager;
import com.github.retrooper.packetevents.manager.protocol.ProtocolManager;
import com.github.retrooper.packetevents.manager.server.ServerManager;
import com.github.retrooper.packetevents.netty.NettyManager;
import com.github.retrooper.packetevents.protocol.component.ComponentTypes;
import org.junit.jupiter.api.BeforeAll;
import com.github.retrooper.packetevents.protocol.component.PatchableComponentMap;
import com.github.retrooper.packetevents.protocol.component.StaticComponentMap;
import com.github.retrooper.packetevents.protocol.component.builtin.item.ItemEnchantments;
import com.github.retrooper.packetevents.protocol.component.builtin.item.LodestoneTracker;
import com.github.retrooper.packetevents.protocol.item.enchantment.type.EnchantmentType;
import java.lang.reflect.Proxy;
import com.github.retrooper.packetevents.protocol.nbt.NBTCompound;
import com.github.retrooper.packetevents.protocol.nbt.NBTLong;
import com.github.retrooper.packetevents.protocol.nbt.NBTString;
import me.sunsetrqsv.antiseedcracker.audit.BedrockDatapackGenerator;
import me.sunsetrqsv.antiseedcracker.audit.WorldConfigAuditor;
import me.sunsetrqsv.antiseedcracker.commands.AdminCommand;
import me.sunsetrqsv.antiseedcracker.config.ConfigMigrator;
import me.sunsetrqsv.antiseedcracker.config.PluginConfig;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor.ReconEvaluation;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor.ReconTier;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor.VisitSample;
import me.sunsetrqsv.antiseedcracker.packets.AntiEspInterceptor;
import me.sunsetrqsv.antiseedcracker.packets.MapSeedInterceptor;
import me.sunsetrqsv.antiseedcracker.report.DiagnosticReportGenerator;
import me.sunsetrqsv.antiseedcracker.report.DiagnosticReportGenerator.ReportSnapshot;
import me.sunsetrqsv.antiseedcracker.ui.ChatTheme;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier.CheckResult;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier.Status;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class V650HardeningTest {

    @BeforeAll
    static void initPacketEventsSettingsStub() {
        if (PacketEvents.getAPI() == null) {
            PacketEvents.setAPI(new PacketEventsAPI<Object>() {
                @Override public void load() {}
                @Override public boolean isLoaded() { return true; }
                @Override public void init() {}
                @Override public boolean isInitialized() { return true; }
                @Override public void terminate() {}
                @Override public boolean isTerminated() { return false; }
                @Override public Object getPlugin() { return null; }
                @Override public ServerManager getServerManager() { return null; }
                @Override public ProtocolManager getProtocolManager() { return null; }
                @Override public PlayerManager getPlayerManager() { return null; }
                @Override public NettyManager getNettyManager() { return null; }
                @Override public ChannelInjector getInjector() { return null; }
            });
        }
    }

    @Test
    void antiEspScrubsEquipmentDurabilityEnchantsAndPreservesGlint() {
        PatchableComponentMap sword = new PatchableComponentMap(StaticComponentMap.EMPTY);
        sword.set(ComponentTypes.DAMAGE, 120);
        sword.set(ComponentTypes.ENCHANTMENTS,
                new ItemEnchantments(Map.of(
                (EnchantmentType) Proxy.newProxyInstance(
                        EnchantmentType.class.getClassLoader(),
                        new Class<?>[]{EnchantmentType.class},
                        (proxy, method, args) -> null), 5)));
        sword.set(ComponentTypes.LODESTONE_TRACKER, new LodestoneTracker(null, true));
        NBTCompound custom = new NBTCompound();
        custom.setTag("model_id", new NBTString("ruby_blade"));
        sword.set(ComponentTypes.CUSTOM_DATA, custom);

        assertTrue(AntiEspInterceptor.scrubEquipmentComponents(sword, false));
        assertFalse(sword.has(ComponentTypes.DAMAGE));
        assertFalse(sword.has(ComponentTypes.ENCHANTMENTS));
        assertFalse(sword.has(ComponentTypes.LODESTONE_TRACKER));
        assertEquals(Boolean.TRUE, sword.getOptional(ComponentTypes.ENCHANTMENT_GLINT_OVERRIDE).orElse(null));
        assertTrue(sword.has(ComponentTypes.CUSTOM_DATA));

        assertTrue(AntiEspInterceptor.scrubEquipmentComponents(sword, true));
        assertFalse(sword.has(ComponentTypes.CUSTOM_DATA));
    }

    @Test
    void antiEspMetadataItemScrubsLodestoneButKeepsVisualDurability() {
        PatchableComponentMap item = new PatchableComponentMap(StaticComponentMap.EMPTY);
        item.set(ComponentTypes.DAMAGE, 5);
        item.set(ComponentTypes.LODESTONE_TRACKER, new LodestoneTracker(null, true));

        assertTrue(AntiEspInterceptor.scrubMetadataComponents(item, false));
        assertFalse(item.has(ComponentTypes.LODESTONE_TRACKER));
        assertTrue(item.has(ComponentTypes.DAMAGE));
        assertFalse(AntiEspInterceptor.scrubMetadataComponents(item, false));
    }

    @Test
    void antiEspBlockEntityNbtStripsLootTableAndSeedOnly() {
        NBTCompound nbt = new NBTCompound();
        nbt.setTag("id", new NBTString("minecraft:chest"));
        nbt.setTag("LootTable", new NBTString("minecraft:chests/simple_dungeon"));
        nbt.setTag("LootTableSeed", new NBTLong(987654321L));
        nbt.setTag("loot_table_seed", new NBTLong(12345L));

        assertTrue(AntiEspInterceptor.scrubBlockEntityNbt(nbt));
        assertFalse(nbt.contains("LootTable"));
        assertFalse(nbt.contains("LootTableSeed"));
        assertFalse(nbt.contains("loot_table_seed"));
        assertTrue(nbt.contains("id"));
        assertFalse(AntiEspInterceptor.scrubBlockEntityNbt(nbt));
    }

    @Test
    void antiEspMasksCombatAttributesAndLivingHealthOnly() {
        assertTrue(AntiEspInterceptor.isSensitivePlayerAttributeKey("minecraft:max_health"));
        assertTrue(AntiEspInterceptor.isSensitivePlayerAttributeKey("minecraft:generic.max_health"));
        assertTrue(AntiEspInterceptor.isSensitivePlayerAttributeKey("minecraft:armor"));
        assertTrue(AntiEspInterceptor.isSensitivePlayerAttributeKey("armor_toughness"));
        assertFalse(AntiEspInterceptor.isSensitivePlayerAttributeKey("minecraft:movement_speed"));
        assertFalse(AntiEspInterceptor.isSensitivePlayerAttributeKey("minecraft:scale"));

        assertEquals(20.0f, AntiEspInterceptor.maskOtherPlayerHealth(6.5f));
        assertNull(AntiEspInterceptor.maskOtherPlayerHealth(0.0f));
        assertNull(AntiEspInterceptor.maskOtherPlayerHealth(-1.0f));
        assertNull(AntiEspInterceptor.maskOtherPlayerHealth(20.0f));
    }

    @Test
    void bedrockDatapackGeneratorCreatesValidZipDetectedByAuditor(@TempDir Path tmp) throws Exception {
        Path worldDir = tmp.resolve("world");
        Files.createDirectories(worldDir);
        Files.writeString(tmp.resolve("server.properties"), "level-name=world\n");

        BedrockDatapackGenerator.GenerationResult r1 = BedrockDatapackGenerator.generateForWorld(worldDir);
        assertTrue(Files.isRegularFile(r1.outputPath()));
        assertTrue(r1.overworldRandomName().startsWith("asc:bedrock_floor_"));

        WorldConfigAuditor.AuditReport audit = WorldConfigAuditor.auditServerRoot(tmp.toFile());
        assertTrue(audit.bedrockDatapackDetected());

        BedrockDatapackGenerator.GenerationResult r2 = BedrockDatapackGenerator.generateForWorld(worldDir);
        assertNotEquals(r1.overworldRandomName(), r2.overworldRandomName());
    }

    @Test
    void auditorWalksWorldgenDirectlyEvenWhenDatapackHasOver300OtherFiles(@TempDir Path tmp) throws Exception {
        Path worldDir = tmp.resolve("world");
        Path recipesDir = worldDir.resolve("datapacks/huge_pack/data/custom/recipes");
        Files.createDirectories(recipesDir);
        for (int i = 0; i < 300; i++) {
            Files.writeString(recipesDir.resolve("r_" + i + ".json"), "{}");
        }
        Path ruleDir = worldDir.resolve("datapacks/huge_pack/data/minecraft/worldgen/material_rule");
        Files.createDirectories(ruleDir);
        Files.writeString(ruleDir.resolve("overworld_bedrock.json"), "{}");
        Files.writeString(tmp.resolve("server.properties"), "level-name=world\n");

        WorldConfigAuditor.AuditReport audit = WorldConfigAuditor.auditServerRoot(tmp.toFile());
        assertTrue(audit.bedrockDatapackDetected());
    }

    @Test
    void auditorRequiresAll21Paper264ManualSalts(@TempDir Path tmp) throws Exception {
        Path configDir = tmp.resolve("config");
        Files.createDirectories(configDir);

        StringBuilder partial = new StringBuilder("structure-seeds:\n  generate-random-seeds-for-all: false\n  structure-sets:\n");
        List<String> lines = WorldConfigAuditor.generateRandomPaper264Salts();
        int added = 0;
        for (String line : lines) {
            if (line.trim().startsWith("minecraft:")) {
                if (added < 18) {
                    partial.append(line).append("\n");
                    added++;
                }
            }
        }
        Files.writeString(configDir.resolve("paper-world-defaults.yml"), partial.toString());
        WorldConfigAuditor.AuditReport partialAudit = WorldConfigAuditor.auditServerRoot(tmp.toFile());
        assertFalse(partialAudit.paperStructureSeedsRandom());

        Files.writeString(configDir.resolve("paper-world-defaults.yml"), String.join("\n", lines) + "\n");
        WorldConfigAuditor.AuditReport fullAudit = WorldConfigAuditor.auditServerRoot(tmp.toFile());
        assertTrue(fullAudit.paperStructureSeedsRandom());
    }

    @Test
    void recon3EscalatesHighConfidenceSameTypeDesertPyramidHopper() {
        long base = 1_700_000_000_000L;
        List<VisitSample> sameTypeHopper = List.of(
                new VisitSample(base,           "desert_pyramid",   0,    0, 9, 9, 9.17),
                new VisitSample(base + 120_000, "desert_pyramid", 600,  400, 9, 9, 9.17),
                new VisitSample(base + 240_000, "desert_pyramid", 100,  900, 9, 9, 9.17),
                new VisitSample(base + 360_000, "desert_pyramid", -500, 200, 9, 9, 9.17),
                new VisitSample(base + 480_000, "desert_pyramid", 200, -400, 9, 9, 9.17)
        );
        ReconEvaluation eval = StructureReconMonitor.evaluateVisits(sameTypeHopper, 0, 0);
        assertEquals(ReconTier.SUSPICIOUS, eval.tier());
    }

    @Test
    void mapSeedInterceptorTracksKnownExplorerMapIds() {
        MapSeedInterceptor interceptor = new MapSeedInterceptor(null);
        assertFalse(interceptor.isKnownExplorerMapId(77));
        interceptor.rememberExplorerMapId(77);
        assertTrue(interceptor.isKnownExplorerMapId(77));
        interceptor.clearTrackedMapIds();
        assertFalse(interceptor.isKnownExplorerMapId(77));
    }

    @Test
    void pluginConfigStripsLeadingSlashesAndLoadsAntiEspDefaults() {
        YamlConfiguration yml = new YamlConfiguration();
        yml.set("extra_blocked_commands", List.of("/seedcracker", "///mv info", "  /MVI  "));
        PluginConfig cfg = new PluginConfig(yml);

        assertEquals(List.of("seedcracker", "mv info", "mvi"), cfg.getExtraBlockedCommands());
        assertTrue(cfg.isAntiEspEnabled());
        assertTrue(cfg.isAntiEspObfuscateEquipment());
        assertTrue(cfg.isAntiEspScrubDroppedItems());
        assertTrue(cfg.isAntiEspStripBlockEntityLootSeed());
        assertTrue(cfg.isAntiEspMaskOtherPlayerAttributes());
        assertTrue(cfg.isAntiEspMaskOtherPlayerHealth());
        assertFalse(cfg.isAntiEspStripCustomData());
        assertEquals(8, ConfigMigrator.CURRENT_VERSION);
        assertTrue(AdminCommand.getToggleSpecs().containsKey("antiesp"));
    }

    @Test
    void verifierProbeAntiEspAndLodestoneGap() {
        assertEquals(Status.PASS, ProtectionVerifier.probeAntiEspShield(true, true).status());
        assertEquals(Status.FAIL, ProtectionVerifier.probeAntiEspShield(true, false).status());
        assertEquals(Status.OPT_IN, ProtectionVerifier.probeAntiEspShield(false, false).status());

        WorldConfigAuditor.AuditReport auditWithLodestoneGap = new WorldConfigAuditor.AuditReport(
                false, 22, 0, List.of(), true, true, true, true, 2,
                false, false, false, 12, true, false, true, true);
        CheckResult res = ProtectionVerifier.probePaperWorldgenConfig(auditWithLodestoneGap);
        assertEquals(Status.WARNING, res.status());
        assertTrue(res.summary().contains("lodestone_tracker"));
    }

    @Test
    void chatThemeAndHtmlDashboardRenderCleanResponsiveOutput() {
        String plainMini = PlainTextComponentSerializer.plainText().serialize(
                ChatTheme.parseUserText("<#5EEAD4>Protected</#5EEAD4>"));
        String plainLegacy = PlainTextComponentSerializer.plainText().serialize(
                ChatTheme.parseUserText("&cBlocked"));
        assertEquals("Protected", plainMini);
        assertEquals("Blocked", plainLegacy);

        CheckResult c = ProtectionVerifier.probeAntiEspShield(true, true);
        var ver = new ProtectionVerifier.VerificationReport(List.of(c), 420L, 1, 1, 0, 0, 0);
        var audit = new WorldConfigAuditor.AuditReport(
                false, 22, 0, List.of(), true, true, true, true, 2,
                false, false, false, 10, true, false, false, true);
        var snap = new ReportSnapshot("deadbeef", "2026-12-29T22:00:00Z", "Paper", "26.4.1",
                25, true, "1-10", "6.5.0", true, List.of("ViaVersion"), ver, audit,
                Map.of("ANTI_ESP_SCRUBBED", 14L, "SEED_COMMAND_BLOCKED", 3L));

        String html = DiagnosticReportGenerator.renderHtml(snap);
        assertTrue(html.contains("<meta name=\"viewport\""));
        assertTrue(html.contains("prefers-color-scheme:light"));
        assertTrue(html.contains("@media print"));
        assertTrue(html.contains("Content-Security-Policy"));
        assertTrue(html.contains("Worldgen &amp; Server Config Audit"));
        assertTrue(html.contains("ViaVersion"));
        assertTrue(html.contains("ANTI_ESP_SCRUBBED"));
        assertFalse(html.toLowerCase().contains("<script"));
        assertFalse(html.contains("Sunrise Edition"));
    }

    @Test
    void bedrockDatapackGeneratorResolvesMc26DimensionSubfolder(@TempDir Path tempDir) throws Exception {
        Path levelRoot = tempDir.resolve("world");
        Path dimFolder = levelRoot.resolve("dimensions/minecraft/overworld");
        Files.createDirectories(dimFolder);
        Files.createDirectories(levelRoot.resolve("datapacks"));
        Files.writeString(levelRoot.resolve("level.dat"), "stub");

        var res = BedrockDatapackGenerator.generateForWorld(dimFolder);
        assertEquals(levelRoot.resolve("datapacks").resolve(BedrockDatapackGenerator.DEFAULT_FILENAME), res.outputPath());
        assertTrue(Files.isRegularFile(res.outputPath()));
    }
}
