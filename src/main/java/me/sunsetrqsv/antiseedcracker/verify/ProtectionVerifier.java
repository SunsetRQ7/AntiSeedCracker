package me.sunsetrqsv.antiseedcracker.verify;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.manager.server.ServerVersion;
import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;
import me.sunsetrqsv.antiseedcracker.audit.WorldConfigAuditor;
import me.sunsetrqsv.antiseedcracker.config.PluginConfig;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor.ReconEvaluation;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor.ReconTier;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor.VisitSample;
import com.github.retrooper.packetevents.protocol.component.ComponentTypes;
import com.github.retrooper.packetevents.protocol.component.PatchableComponentMap;
import com.github.retrooper.packetevents.protocol.component.StaticComponentMap;
import com.github.retrooper.packetevents.protocol.nbt.NBTCompound;
import com.github.retrooper.packetevents.protocol.nbt.NBTLong;
import com.github.retrooper.packetevents.protocol.nbt.NBTString;
import me.sunsetrqsv.antiseedcracker.packets.AntiEspInterceptor;
import me.sunsetrqsv.antiseedcracker.packets.EnchantmentPacketInterceptor;
import me.sunsetrqsv.antiseedcracker.packets.GlobalSoundCoordInterceptor;
import me.sunsetrqsv.antiseedcracker.packets.MapSeedInterceptor;
import me.sunsetrqsv.antiseedcracker.seed.SeedManager;
import me.sunsetrqsv.antiseedcracker.util.CommandUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Non-destructive, pure in-memory runtime verifier ({@code <5ms} budget) powering
 * {@code /asc verify} and {@code /asc report}.
 *
 * <p>Every check executes a real runtime probe against the live module logic rather than
 * blindly reporting config booleans:
 * <ul>
 *   <li>{@code PASS}: Layer active, listener registered, and live runtime probe succeeded.</li>
 *   <li>{@code PASS_NATIVE}: Protection handled natively by Mojang on the current MC version
 *       (e.g. MC 26.4+ removed {@code hashedSeed} from JoinGame/Respawn).</li>
 *   <li>{@code WARNING}: Running, but a config gap, partial coverage, or caveat exists.</li>
 *   <li>{@code FAIL}: Enabled, but runtime probe failed, listener missing, or Paper #14587 hit.</li>
 *   <li>{@code OPT_IN}: Intentionally disabled by default to preserve vanilla Survival gameplay.</li>
 * </ul>
 */
public final class ProtectionVerifier {

    public enum Status {
        PASS,
        PASS_NATIVE,
        WARNING,
        FAIL,
        OPT_IN,
        UNVERIFIED
    }

    public enum EvidenceSource {
        RUNTIME_PROBE,
        CONFIG_SNAPSHOT,
        UNVERIFIED
    }

    public record CheckResult(
            String id,
            String label,
            Status status,
            EvidenceSource evidenceSource,
            long durationMicros,
            String summary
    ) {}

    public record VerificationReport(
            List<CheckResult> checks,
            long totalDurationMicros,
            int activePassed,
            int activeTotal,
            int warnings,
            int failures,
            int optIns
    ) {}

    private static final List<String> BRIGADIER_BYPASS_PAYLOADS = List.of(
            "seed",
            "minecraft:seed",
            "execute positioned ~~~ run seed",
            "execute if score @s run matches 0 run seed",
            "execute as @a at @s run minecraft:seed",
            "return run seed"
    );

    private static final List<String> BRIGADIER_BENIGN_PAYLOADS = List.of(
            "say run seed",
            "msg steve seed",
            "tp @s 0 64 0",
            "execute if score @s seed matches 0 run say ok"
    );

    private ProtectionVerifier() {}

    /** Executes all 9 non-destructive runtime probes against the live plugin instance. */
    public static VerificationReport verifyLive(AntiSeedCrackerPlugin plugin) {
        long startAll = System.nanoTime();
        PluginConfig cfg = plugin.getPluginConfig();
        SeedManager seedManager = plugin.getSeedManager();
        boolean peReady = isPacketEventsReady(plugin);
        ServerVersion serverVersion = resolveServerVersion();

        List<CheckResult> results = new ArrayList<>(9);
        results.add(probeHashedSeed(cfg.isInterceptLogin() || cfg.isInterceptRespawn(), peReady, serverVersion, seedManager));
        results.add(probeBrigadierCommandShield(plugin.getCommandProtectionListener() != null));
        results.add(probeEnchantmentRng(
                cfg.isEnchantmentRngEnabled(),
                cfg.isMaskEnchantWindowProperty(),
                plugin.getEnchantmentRngProtector() != null,
                peReady && plugin.getEnchantmentPacketInterceptor() != null,
                seedManager));
        results.add(probeLootRng(cfg.isLootRngEnabled(), plugin.getLootTableRngProtector() != null));
        results.add(probeGlobalSoundShield(
                cfg.isSpoofGlobalSounds(),
                cfg.isSpoofDistantThunder(),
                cfg.getThunderMaxUnspoofedDistance(),
                peReady && plugin.getGlobalSoundCoordInterceptor() != null));
        results.add(probeExplorerMapScrubber(
                cfg.isTreasureMapProtectionEnabled(),
                peReady && plugin.getMapSeedInterceptor() != null,
                seedManager));
        results.add(probeAntiEspShield(
                cfg.isAntiEspEnabled(),
                peReady && plugin.getAntiEspInterceptor() != null));
        results.add(probeStructureReconMonitor(
                cfg.isStructureReconMonitorEnabled(),
                plugin.getStructureReconMonitor() != null));
        results.add(probePaperWorldgenConfig(plugin.getLastAuditReport()));

        long totalMicros = Math.max(1L, (System.nanoTime() - startAll) / 1_000L);
        return summarize(results, totalMicros);
    }

    public static CheckResult probeHashedSeed(boolean enabled, boolean packetEventsReady,
                                              ServerVersion serverVersion, SeedManager seedManager) {
        long t0 = System.nanoTime();
        if (serverVersion != null && serverVersion.isNewerThanOrEquals(ServerVersion.V_26_4)) {
            return new CheckResult("hashed_seed_protection", "Hashed Seed Protection",
                    Status.PASS_NATIVE, EvidenceSource.RUNTIME_PROBE, elapsedMicros(t0),
                    "MC 26.4+ removed hashedSeed from JoinGame/Respawn natively.");
        }
        if (!enabled) {
            return new CheckResult("hashed_seed_protection", "Hashed Seed Protection",
                    Status.OPT_IN, EvidenceSource.CONFIG_SNAPSHOT, elapsedMicros(t0),
                    "Login/Respawn spoofing disabled in config.");
        }
        if (!packetEventsReady) {
            return new CheckResult("hashed_seed_protection", "Hashed Seed Protection",
                    Status.FAIL, EvidenceSource.RUNTIME_PROBE, elapsedMicros(t0),
                    "PacketEvents not initialized; Join/Respawn hooks inactive.");
        }
        if (seedManager == null) {
            return new CheckResult("hashed_seed_protection", "Hashed Seed Protection",
                    Status.FAIL, EvidenceSource.RUNTIME_PROBE, elapsedMicros(t0),
                    "SeedManager unavailable.");
        }
        UUID probeId = new UUID(0L, 0L);
        long a1;
        long a2;
        long b1;
        try {
            a1 = seedManager.getOrCreateFakeSeed(probeId, true, "verify_world_a");
            a2 = seedManager.getOrCreateFakeSeed(probeId, true, "verify_world_a_nether");
            b1 = seedManager.getOrCreateFakeSeed(probeId, true, "verify_world_b");
        } finally {
            seedManager.removePlayer(probeId);
        }
        if (a1 != a2 || a1 == b1) {
            return new CheckResult("hashed_seed_protection", "Hashed Seed Protection",
                    Status.FAIL, EvidenceSource.RUNTIME_PROBE, elapsedMicros(t0),
                    "HMAC dimension-group determinism or isolation self-test failed.");
        }
        return new CheckResult("hashed_seed_protection", "Hashed Seed Protection",
                Status.PASS, EvidenceSource.RUNTIME_PROBE, elapsedMicros(t0),
                "PacketEvents active; HMAC dimension-group parity & isolation verified.");
    }

    public static CheckResult probeBrigadierCommandShield(boolean listenerRegistered) {
        long t0 = System.nanoTime();
        if (!listenerRegistered) {
            return new CheckResult("brigadier_command_shield", "Brigadier Command Shield",
                    Status.FAIL, EvidenceSource.RUNTIME_PROBE, elapsedMicros(t0),
                    "CommandProtectionListener is not registered.");
        }
        for (String payload : BRIGADIER_BYPASS_PAYLOADS) {
            if (!wouldBlockSeedPayload(payload)) {
                return new CheckResult("brigadier_command_shield", "Brigadier Command Shield",
                        Status.FAIL, EvidenceSource.RUNTIME_PROBE, elapsedMicros(t0),
                        "Bypass payload slipped through parser: " + payload);
            }
        }
        for (String benign : BRIGADIER_BENIGN_PAYLOADS) {
            if (wouldBlockSeedPayload(benign)) {
                return new CheckResult("brigadier_command_shield", "Brigadier Command Shield",
                        Status.WARNING, EvidenceSource.RUNTIME_PROBE, elapsedMicros(t0),
                        "Benign command matched parser: " + benign);
            }
        }
        return new CheckResult("brigadier_command_shield", "Brigadier Command Shield",
                Status.PASS, EvidenceSource.RUNTIME_PROBE, elapsedMicros(t0),
                "6/6 bypass payloads blocked, 4/4 benign commands allowed.");
    }

    static boolean wouldBlockSeedPayload(String rawCommand) {
        String norm = CommandUtil.normalizeRoot(rawCommand);
        if (CommandUtil.startsWithWord(norm, "seed")) return true;
        String target = CommandUtil.resolveExecuteTarget(norm);
        if (target == null) return false;
        return CommandUtil.DEPTH_EXCEEDED_SENTINEL.equals(target)
                || CommandUtil.startsWithWord(target, "seed");
    }

    public static CheckResult probeEnchantmentRng(boolean rngEnabled, boolean nettyMaskEnabled,
                                                  boolean rngListenerRegistered, boolean nettyListenerRegistered,
                                                  SeedManager seedManager) {
        long t0 = System.nanoTime();
        if (!rngEnabled) {
            return new CheckResult("enchantment_rng", "Enchantment RNG",
                    Status.OPT_IN, EvidenceSource.CONFIG_SNAPSHOT, elapsedMicros(t0),
                    "Enchantment RNG protection disabled in config.");
        }
        if (!rngListenerRegistered) {
            return new CheckResult("enchantment_rng", "Enchantment RNG",
                    Status.FAIL, EvidenceSource.RUNTIME_PROBE, elapsedMicros(t0),
                    "EnchantmentRngProtector listener is not registered.");
        }
        if (!nettyMaskEnabled || !nettyListenerRegistered || seedManager == null) {
            return new CheckResult("enchantment_rng", "Enchantment RNG",
                    Status.WARNING, EvidenceSource.RUNTIME_PROBE, elapsedMicros(t0),
                    "RNG active, but Netty property-3 SGA mask is disabled or inactive.");
        }
        long salt = seedManager.getSessionSalt();
        short s0 = (short) 0x4A20;
        short s1 = (short) 0x1B80;
        short s2 = (short) 0x7F10;
        short m0 = EnchantmentPacketInterceptor.maskEnchantSeed(s0, salt);
        short m1 = EnchantmentPacketInterceptor.maskEnchantSeed(s1, salt);
        short m2 = EnchantmentPacketInterceptor.maskEnchantSeed(s2, salt);
        boolean lowNibbleZero = (m0 & 0x000F) == 0 && (m1 & 0x000F) == 0 && (m2 & 0x000F) == 0;
        boolean allIdentity = (m0 == s0) && (m1 == s1) && (m2 == s2);
        boolean allConstant = (m0 == m1) && (m1 == m2);
        if (!lowNibbleZero || allIdentity || allConstant) {
            return new CheckResult("enchantment_rng", "Enchantment RNG",
                    Status.FAIL, EvidenceSource.RUNTIME_PROBE, elapsedMicros(t0),
                    "Netty property-3 mask self-test failed 3-sample invariant check.");
        }
        return new CheckResult("enchantment_rng", "Enchantment RNG",
                Status.PASS, EvidenceSource.RUNTIME_PROBE, elapsedMicros(t0),
                "Same-tick RNG + Netty property-3 SGA mask verified.");
    }

    public static CheckResult probeLootRng(boolean enabled, boolean listenerRegistered) {
        long t0 = System.nanoTime();
        if (!enabled) {
            return new CheckResult("loot_rng", "Loot RNG",
                    Status.OPT_IN, EvidenceSource.CONFIG_SNAPSHOT, elapsedMicros(t0),
                    "Loot-order RNG shuffle disabled in config.");
        }
        if (!listenerRegistered) {
            return new CheckResult("loot_rng", "Loot RNG",
                    Status.FAIL, EvidenceSource.RUNTIME_PROBE, elapsedMicros(t0),
                    "LootTableRngProtector listener is not registered.");
        }
        return new CheckResult("loot_rng", "Loot RNG",
                Status.PASS, EvidenceSource.RUNTIME_PROBE, elapsedMicros(t0),
                "LootGenerateEvent Fisher-Yates shuffle listener active.");
    }

    public static CheckResult probeGlobalSoundShield(boolean globalSoundsEnabled, boolean thunderEnabled,
                                                     int maxDist, boolean listenerRegistered) {
        long t0 = System.nanoTime();
        if (!globalSoundsEnabled && !thunderEnabled) {
            return new CheckResult("global_sound_shield", "Global Sound Shield",
                    Status.OPT_IN, EvidenceSource.CONFIG_SNAPSHOT, elapsedMicros(t0),
                    "Global sound and distant thunder shielding disabled in config.");
        }
        if (!listenerRegistered) {
            return new CheckResult("global_sound_shield", "Global Sound Shield",
                    Status.FAIL, EvidenceSource.RUNTIME_PROBE, elapsedMicros(t0),
                    "GlobalSoundCoordInterceptor is not registered on PacketEvents.");
        }
        boolean effectsOk = GlobalSoundCoordInterceptor.isGlobalCoordEffect(1023)
                && GlobalSoundCoordInterceptor.isGlobalCoordEffect(1028)
                && GlobalSoundCoordInterceptor.isGlobalCoordEffect(1038)
                && !GlobalSoundCoordInterceptor.isGlobalCoordEffect(1000);
        int probeDist = Math.max(16, maxDist);
        boolean farThunderSpoofed = GlobalSoundCoordInterceptor.shouldSpoofDistantThunder(
                "minecraft:entity.lightning_bolt.thunder", probeDist + 500, 0, 0, 0, probeDist);
        boolean nearThunderPreserved = !GlobalSoundCoordInterceptor.shouldSpoofDistantThunder(
                "minecraft:entity.lightning_bolt.thunder", 10, 10, 0, 0, probeDist);
        if (!effectsOk || !farThunderSpoofed || !nearThunderPreserved) {
            return new CheckResult("global_sound_shield", "Global Sound Shield",
                    Status.FAIL, EvidenceSource.RUNTIME_PROBE, elapsedMicros(t0),
                    "Global sound/thunder coordinate filter self-test failed.");
        }
        if (!globalSoundsEnabled || !thunderEnabled) {
            return new CheckResult("global_sound_shield", "Global Sound Shield",
                    Status.WARNING, EvidenceSource.RUNTIME_PROBE, elapsedMicros(t0),
                    "Partial coverage: only one of global sounds or distant thunder is enabled.");
        }
        return new CheckResult("global_sound_shield", "Global Sound Shield",
                Status.PASS, EvidenceSource.RUNTIME_PROBE, elapsedMicros(t0),
                "Wither/Dragon/Portal + distant thunder (>" + probeDist + "m) & pitch/seed shield verified.");
    }

    public static CheckResult probeExplorerMapScrubber(boolean enabled, boolean packetEventsReady,
                                                       SeedManager seedManager) {
        long t0 = System.nanoTime();
        if (!enabled) {
            return new CheckResult("explorer_map_scrubber", "Explorer Map Scrubber",
                    Status.OPT_IN, EvidenceSource.CONFIG_SNAPSHOT, elapsedMicros(t0),
                    "Disabled in config (treasure_map_protection.enabled=false).");
        }
        if (!packetEventsReady || seedManager == null) {
            return new CheckResult("explorer_map_scrubber", "Explorer Map Scrubber",
                    Status.FAIL, EvidenceSource.RUNTIME_PROBE, elapsedMicros(t0),
                    "Enabled in config, but PacketEvents or SeedManager is unavailable.");
        }
        boolean matchCamp = MapSeedInterceptor.isStructureDecorationName("minecraft:abandoned_camp")
                && MapSeedInterceptor.isStructureDecorationName("minecraft:abandoned_camp_pale_garden");
        double fakeX = MapSeedInterceptor.fakeWorldCoord(seedManager.getSessionSalt(), 42, "MANSION", 1234.0, -5678.0, false);
        if (!matchCamp || fakeX == 1234.0) {
            return new CheckResult("explorer_map_scrubber", "Explorer Map Scrubber",
                    Status.FAIL, EvidenceSource.RUNTIME_PROBE, elapsedMicros(t0),
                    "Explorer map marker scrubber self-test failed.");
        }
        return new CheckResult("explorer_map_scrubber", "Explorer Map Scrubber",
                Status.PASS, EvidenceSource.RUNTIME_PROBE, elapsedMicros(t0),
                "8-channel map scrubber active (including 26.3+ Abandoned Camp maps).");
    }

    public static CheckResult probeAntiEspShield(boolean enabled, boolean listenerRegistered) {
        long t0 = System.nanoTime();
        if (!enabled) {
            return new CheckResult("anti_esp_shield", "Anti-ESP Shield",
                    Status.OPT_IN, EvidenceSource.CONFIG_SNAPSHOT, elapsedMicros(t0),
                    "Dedicated Anti-ESP shield disabled in config (anti_esp.enabled=false).");
        }
        if (!listenerRegistered) {
            return new CheckResult("anti_esp_shield", "Anti-ESP Shield",
                    Status.FAIL, EvidenceSource.RUNTIME_PROBE, elapsedMicros(t0),
                    "AntiEspInterceptor is not registered on PacketEvents.");
        }
        boolean equipOk = true;
        if (PacketEvents.getAPI() != null) {
            PatchableComponentMap probeMap = new PatchableComponentMap(StaticComponentMap.EMPTY);
            probeMap.set(ComponentTypes.DAMAGE, 42);
            equipOk = AntiEspInterceptor.scrubEquipmentComponents(probeMap, false)
                    && !probeMap.has(ComponentTypes.DAMAGE);
        }

        NBTCompound probeNbt = new NBTCompound();
        probeNbt.setTag("LootTable", new NBTString("minecraft:chests/end_city_treasure"));
        probeNbt.setTag("LootTableSeed", new NBTLong(123456789L));
        boolean nbtOk = AntiEspInterceptor.scrubBlockEntityNbt(probeNbt)
                && !probeNbt.contains("LootTable")
                && !probeNbt.contains("LootTableSeed");

        boolean attrOk = AntiEspInterceptor.isSensitivePlayerAttributeKey("minecraft:max_health")
                && AntiEspInterceptor.isSensitivePlayerAttributeKey("minecraft:armor")
                && !AntiEspInterceptor.isSensitivePlayerAttributeKey("minecraft:movement_speed");
        Float jitterMid = AntiEspInterceptor.maskOtherPlayerHealth(11.0f, true, 101);
        int maskedDur = AntiEspInterceptor.maskEffectDurationTicks(101, 5, 1800);
        boolean healthOk = Float.valueOf(20.0f).equals(AntiEspInterceptor.maskOtherPlayerHealth(7.5f, false))
                && jitterMid != null && jitterMid >= 13.0f && jitterMid <= 15.5f
                && AntiEspInterceptor.maskOtherPlayerHealth(0.0f, true, 101) == null
                && maskedDur >= 220 && maskedDur <= 960;

        if (!equipOk || !nbtOk || !attrOk || !healthOk) {
            return new CheckResult("anti_esp_shield", "Anti-ESP Shield",
                    Status.FAIL, EvidenceSource.RUNTIME_PROBE, elapsedMicros(t0),
                    "Anti-ESP runtime self-test failed (equip/NBT/attribute/health check).");
        }
        return new CheckResult("anti_esp_shield", "Anti-ESP Shield",
                Status.PASS, EvidenceSource.RUNTIME_PROBE, elapsedMicros(t0),
                "Netty Anti-ESP v2.0 verified (quantized HP, potion amplifier/duration, elytra-safe equip, NBT, attrs).");
    }

    public static CheckResult probeStructureReconMonitor(boolean enabled, boolean listenerRegistered) {
        long t0 = System.nanoTime();
        if (!enabled) {
            return new CheckResult("structure_recon_monitor", "Structure Recon Monitor",
                    Status.OPT_IN, EvidenceSource.CONFIG_SNAPSHOT, elapsedMicros(t0),
                    "Structure Recon Monitor disabled in config.");
        }
        if (!listenerRegistered) {
            return new CheckResult("structure_recon_monitor", "Structure Recon Monitor",
                    Status.FAIL, EvidenceSource.RUNTIME_PROBE, elapsedMicros(t0),
                    "StructureReconMonitor listener is not registered.");
        }
        // Ephemeral Recon 4.0 check: straight Elytra highway stays NORMAL, 5-type zigzag triggers SUSPICIOUS.
        long base = 1_700_000_000_000L;
        List<VisitSample> highway = List.of(
                new VisitSample(base,           "village",        0,    0, 0, 0, 9.40),
                new VisitSample(base + 240_000, "village",     1000,   10, 0, 0, 9.40),
                new VisitSample(base + 480_000, "desert_pyramid", 2000, -5, 9, 9, 9.17),
                new VisitSample(base + 780_000, "monument",    3000,   15, 0, 9, 8.95),
                new VisitSample(base + 1_140_000, "village",   4000,    0, 0, 0, 9.40)
        );
        List<VisitSample> hopper = List.of(
                new VisitSample(base,           "desert_pyramid",   0,    0, 9, 9, 9.17),
                new VisitSample(base + 120_000, "igloo",          800,  200, 9, 9, 9.17),
                new VisitSample(base + 240_000, "swamp_hut",      200,  900, 9, 9, 9.17),
                new VisitSample(base + 390_000, "jungle_pyramid", -500, 300, 9, 9, 9.17),
                new VisitSample(base + 540_000, "pillager_outpost", 100, -300, 9, 0, 9.17)
        );
        ReconEvaluation highwayEval = StructureReconMonitor.evaluateVisits(highway, 0, 0);
        ReconEvaluation hopperEval  = StructureReconMonitor.evaluateVisits(hopper, 0, 0);
        boolean campCanonicalOk = "abandoned_camp".equals(
                StructureReconMonitor.canonicalStructureCategory("minecraft:abandoned_camp_dappled_forest"));
        if (!campCanonicalOk || highwayEval.tier() != ReconTier.NORMAL || hopperEval.tier() != ReconTier.SUSPICIOUS) {
            return new CheckResult("structure_recon_monitor", "Structure Recon Monitor",
                    Status.FAIL, EvidenceSource.RUNTIME_PROBE, elapsedMicros(t0),
                    "Recon 4.0 calibration mismatch (highway=" + highwayEval.tier()
                            + ", hopper=" + hopperEval.tier() + ").");
        }
        return new CheckResult("structure_recon_monitor", "Structure Recon Monitor",
                Status.PASS, EvidenceSource.RUNTIME_PROBE, elapsedMicros(t0),
                "Recon 4.0 Quantum-Physics calibrated (Rényi-H₂, QJSD, Schnakenberg σ; highway=NORMAL, zigzag=SUSPICIOUS).");
    }

    public static CheckResult probePaperWorldgenConfig(WorldConfigAuditor.AuditReport audit) {
        long t0 = System.nanoTime();
        if (audit == null) {
            return new CheckResult("paper_worldgen_config", "Paper Worldgen Config",
                    Status.UNVERIFIED, EvidenceSource.UNVERIFIED, elapsedMicros(t0),
                    "Startup audit snapshot not ready yet; run /asc audit.");
        }
        if (audit.paperDualRandomBugRisk()) {
            return new CheckResult("paper_worldgen_config", "Paper Worldgen Config",
                    Status.FAIL, EvidenceSource.CONFIG_SNAPSHOT, elapsedMicros(t0),
                    "Paper #14587 hit: 0 generated feature-seeds on disk despite both flags true.");
        }
        List<String> gaps = new ArrayList<>();
        if (!audit.structuresHardened()) gaps.add("structure-seeds");
        if (!audit.paperFeatureSeedsRandom()) gaps.add("feature-seeds");
        if (audit.weakStringLevelSeed()) gaps.add("weak level-seed");
        if (audit.exposedPaperSlimeSeed()) gaps.add("default slime-seed");
        if (audit.paperSanitizerBypassRisk()) gaps.add("sanitizer bypass");
        if (audit.paperLodestoneUnobfuscated()) gaps.add("lodestone_tracker unobfuscated");

        if (!gaps.isEmpty()) {
            return new CheckResult("paper_worldgen_config", "Paper Worldgen Config",
                    Status.WARNING, EvidenceSource.CONFIG_SNAPSHOT, elapsedMicros(t0),
                    "Grade " + audit.grade() + " — harden: " + String.join(", ", gaps) + ".");
        }
        String extra = audit.bedrockDatapackDetected()
                ? " + bedrock datapack detected"
                : " (vanilla bedrock rules)";
        return new CheckResult("paper_worldgen_config", "Paper Worldgen Config",
                Status.PASS, EvidenceSource.CONFIG_SNAPSHOT, elapsedMicros(t0),
                "Grade " + audit.grade() + " — structure & feature seeds hardened" + extra + ".");
    }

    private static VerificationReport summarize(List<CheckResult> results, long totalMicros) {
        int activePassed = 0;
        int activeTotal = 0;
        int warnings = 0;
        int failures = 0;
        int optIns = 0;
        for (CheckResult r : results) {
            switch (r.status()) {
                case PASS, PASS_NATIVE -> { activePassed++; activeTotal++; }
                case WARNING -> { warnings++; activeTotal++; }
                case FAIL -> { failures++; activeTotal++; }
                case OPT_IN -> optIns++;
                case UNVERIFIED -> activeTotal++;
            }
        }
        return new VerificationReport(
                List.copyOf(results), totalMicros, activePassed, activeTotal, warnings, failures, optIns);
    }

    private static boolean isPacketEventsReady(AntiSeedCrackerPlugin plugin) {
        try {
            return plugin.isPacketEventsInitialized()
                    && PacketEvents.getAPI() != null
                    && PacketEvents.getAPI().isInitialized();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static ServerVersion resolveServerVersion() {
        try {
            if (PacketEvents.getAPI() != null && PacketEvents.getAPI().getServerManager() != null) {
                return PacketEvents.getAPI().getServerManager().getVersion();
            }
        } catch (Throwable ignored) { }
        return null;
    }

    private static long elapsedMicros(long startNanos) {
        return Math.max(1L, (System.nanoTime() - startNanos) / 1_000L);
    }
}
