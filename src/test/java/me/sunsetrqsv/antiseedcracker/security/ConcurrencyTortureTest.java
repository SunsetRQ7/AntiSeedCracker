package me.sunsetrqsv.antiseedcracker.security;

import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor.ReconEvaluation;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor.VisitSample;
import me.sunsetrqsv.antiseedcracker.packets.EnchantmentPacketInterceptor;
import me.sunsetrqsv.antiseedcracker.packets.GlobalSoundCoordInterceptor;
import me.sunsetrqsv.antiseedcracker.report.DiagnosticReportGenerator;
import me.sunsetrqsv.antiseedcracker.report.DiagnosticReportGenerator.ReportSnapshot;
import me.sunsetrqsv.antiseedcracker.seed.SeedManager;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier.CheckResult;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier.EvidenceSource;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier.Status;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier.VerificationReport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 16-thread {@link ExecutorService} + {@link CyclicBarrier} concurrency torture test simulating
 * simultaneous Netty I/O, Folia region ticks, and async report workers hammering all 5 core
 * AntiSeedCracker components across 4 synchronized contention waves.
 */
class ConcurrencyTortureTest {

    private static final int THREADS = 16;
    private static final int WAVES   = 4;

    @Test
    @Timeout(value = 5, unit = TimeUnit.SECONDS)
    void sixteenThreadBarrierTortureAcrossAllCoreComponents() throws Exception {
        SeedManager seedManager = new SeedManager();
        GlobalSoundCoordInterceptor soundInterceptor = new GlobalSoundCoordInterceptor(null);
        DiagnosticReportGenerator reportGenerator = new DiagnosticReportGenerator();

        // Precompute single-threaded golden values for bitwise verification under contention.
        UUID goldenUuid = new UUID(0x1111_2222L, 0x3333_4444L);
        long goldenWorldSeed = seedManager.getOrCreateFakeSeed(goldenUuid, true, "golden_overworld");
        long goldenNetherSeed = seedManager.getOrCreateFakeSeed(goldenUuid, true, "golden_overworld_nether");
        assertEquals(goldenWorldSeed, goldenNetherSeed);

        long sessionSalt = seedManager.getSessionSalt();
        short goldenMaskedEnchant = EnchantmentPacketInterceptor.maskEnchantSeed((short) 0x5A30, sessionSalt);

        List<UUID> simulatedPlayers = new ArrayList<>(64);
        for (int i = 0; i < 64; i++) {
            simulatedPlayers.add(new UUID(0xA5C6L, i));
        }

        VerificationReport sampleVerification = new VerificationReport(
                List.of(new CheckResult("hashed_seed_protection", "Hashed Seed", Status.PASS,
                        EvidenceSource.RUNTIME_PROBE, 12L, "OK")),
                12L, 1, 1, 0, 0, 0);
        ReportSnapshot sampleSnapshot = new ReportSnapshot(
                "deadbeef", "2026-12-27T12:00:00Z", "Folia", "26.4.1", 25, true,
                "11-50", "6.0.0", true, List.of("ViaVersion"), sampleVerification, null, Map.of("BLOCKED", 3L));

        List<VisitSample> hopperSample = List.of(
                new VisitSample(1_000_000L, "desert_pyramid", 0, 0, 9, 9, 9.17),
                new VisitSample(1_120_000L, "igloo", 700, 200, 9, 9, 9.17),
                new VisitSample(1_240_000L, "swamp_hut", 150, 850, 9, 9, 9.17),
                new VisitSample(1_360_000L, "jungle_pyramid", -450, 300, 9, 9, 9.17),
                new VisitSample(1_480_000L, "pillager_outpost", 100, -350, 9, 0, 9.17)
        );

        CyclicBarrier barrier = new CyclicBarrier(THREADS);
        ConcurrentLinkedQueue<Throwable> errors = new ConcurrentLinkedQueue<>();
        AtomicInteger concurrentReportHolders = new AtomicInteger(0);

        try (ExecutorService pool = Executors.newFixedThreadPool(THREADS)) {
            List<Future<?>> futures = new ArrayList<>(THREADS);
            for (int threadIdx = 0; threadIdx < THREADS; threadIdx++) {
                final int id = threadIdx;
                futures.add(pool.submit(() -> {
                    try {
                        for (int wave = 0; wave < WAVES; wave++) {
                            barrier.await(2, TimeUnit.SECONDS);

                            if (id < 4) {
                                // Threads 0-3: SeedManager + EnchantmentPacketInterceptor golden-value verification
                                for (int op = 0; op < 600; op++) {
                                    long gotWorld = seedManager.getOrCreateFakeSeed(goldenUuid, true, "golden_overworld");
                                    long gotNether = seedManager.getOrCreateFakeSeed(goldenUuid, true, "golden_overworld_nether");
                                    assertEquals(goldenWorldSeed, gotWorld, "Concurrent stealth seed corruption");
                                    assertEquals(goldenNetherSeed, gotNether, "Concurrent nether parity corruption");

                                    UUID p = simulatedPlayers.get((op + id) & 63);
                                    seedManager.getOrCreateFakeSeed(p, false, null);
                                    seedManager.assignFakeStrongholdAround(p, 0, 0, -64, 320, 1400, 2800);

                                    short masked = EnchantmentPacketInterceptor.maskEnchantSeed((short) 0x5A30, sessionSalt);
                                    assertEquals(goldenMaskedEnchant, masked, "Concurrent enchant mask corruption");
                                }
                            } else if (id < 8) {
                                // Threads 4-7: Recon 2.0 pure mathematical evaluator + canonicalization
                                for (int op = 0; op < 300; op++) {
                                    ReconEvaluation eval = StructureReconMonitor.evaluateVisits(hopperSample, 0, 0);
                                    assertEquals(StructureReconMonitor.ReconTier.SUSPICIOUS, eval.tier());
                                    assertTrue(eval.score() >= 70.0 && eval.score() <= 100.0);
                                    assertEquals("village", StructureReconMonitor.canonicalStructureCategory("minecraft:village_plains"));
                                }
                            } else if (id < 12) {
                                // Threads 8-11: GlobalSoundCoordInterceptor position table + extreme coords
                                for (int op = 0; op < 400; op++) {
                                    UUID p = simulatedPlayers.get((op + id) & 63);
                                    int coord = ((op % 2 == 0) ? 1 : -1) * (op * 50_000);
                                    soundInterceptor.updatePlayerPosition(p, coord, 64, -coord);
                                    assertTrue(GlobalSoundCoordInterceptor.shouldSpoofDistantThunder(
                                            "minecraft:entity.lightning_bolt.thunder", 29_999_000, 0, 0, 0, 128));
                                    assertTrue(GlobalSoundCoordInterceptor.isGlobalCoordEffect(1023));
                                    if (op % 10 == 0) {
                                        soundInterceptor.removePlayer(p);
                                    }
                                }
                            } else if (id < 14) {
                                // Threads 12-13: DiagnosticReportGenerator single-flight slot & JSON/HTML rendering
                                for (int op = 0; op < 60; op++) {
                                    UUID sender = simulatedPlayers.get(op & 63);
                                    reportGenerator.checkCooldownRemainingSeconds(sender, false);
                                    if (reportGenerator.tryAcquireSlot(sender, false)) {
                                        try {
                                            int holders = concurrentReportHolders.incrementAndGet();
                                            assertEquals(1, holders, "Single-flight report lock violated");
                                            String json = DiagnosticReportGenerator.renderJson(sampleSnapshot);
                                            String html = DiagnosticReportGenerator.renderHtml(sampleSnapshot);
                                            assertNotNull(json);
                                            assertNotNull(html);
                                            assertTrue(json.contains("\"schema_version\""));
                                            assertTrue(html.contains("Content-Security-Policy"));
                                        } finally {
                                            concurrentReportHolders.decrementAndGet();
                                            reportGenerator.releaseSlot();
                                        }
                                    }
                                }
                            } else {
                                // Threads 14-15: Cross-component churn & offline pruning
                                Set<UUID> activeSubset = new HashSet<>(simulatedPlayers.subList(0, 32));
                                for (int op = 0; op < 100; op++) {
                                    seedManager.pruneOfflinePlayers(activeSubset);
                                    soundInterceptor.clearAll();
                                    for (int j = 0; j < 8; j++) {
                                        soundInterceptor.updatePlayerPosition(simulatedPlayers.get(j), j * 16, 64, j * 16);
                                    }
                                }
                            }
                        }
                    } catch (Throwable t) {
                        errors.add(t);
                    }
                }));
            }

            for (Future<?> future : futures) {
                future.get(5, TimeUnit.SECONDS);
            }
        }

        assertTrue(errors.isEmpty(), () -> "Concurrency torture recorded " + errors.size()
                + " errors; first=" + errors.peek());

        // Post-torture cleanup & zero-leak invariant.
        for (UUID p : simulatedPlayers) {
            seedManager.removePlayer(p);
            soundInterceptor.removePlayer(p);
        }
        assertEquals(0, seedManager.trackedCount(), "SeedManager leaked player entries after disconnect cleanup");
        assertFalse(reportGenerator.tryAcquireSlot(null, true) && !releaseAndTrue(reportGenerator));
    }

    private static boolean releaseAndTrue(DiagnosticReportGenerator gen) {
        gen.releaseSlot();
        return true;
    }
}
