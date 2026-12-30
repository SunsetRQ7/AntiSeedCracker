package me.sunsetrqsv.antiseedcracker;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.PacketEventsAPI;
import com.github.retrooper.packetevents.injector.ChannelInjector;
import com.github.retrooper.packetevents.manager.player.PlayerManager;
import com.github.retrooper.packetevents.manager.protocol.ProtocolManager;
import com.github.retrooper.packetevents.manager.server.ServerManager;
import com.github.retrooper.packetevents.netty.NettyManager;
import com.github.retrooper.packetevents.protocol.component.ComponentTypes;
import com.github.retrooper.packetevents.protocol.component.PatchableComponentMap;
import com.github.retrooper.packetevents.protocol.component.StaticComponentMap;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor.ConfidenceBand;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor.ReconTier;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor.VisitSample;
import me.sunsetrqsv.antiseedcracker.math.QuantumKinematics;
import me.sunsetrqsv.antiseedcracker.packets.AntiEspInterceptor;
import me.sunsetrqsv.antiseedcracker.seed.SeedManager;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verification suite for AntiSeedCracker 6.5.1:
 * Quantum-inspired information theory, non-equilibrium statistical physics,
 * post-quantum HKDF-SHA512, discrete Laplace DP, Anti-ESP v2.0, and adversarial psychology.
 */
class QuantumPhysicsAndPsychTest {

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
    void renyiCollisionEntropyAndMillerMadowSmallSampleBounds() {
        assertEquals(0.0, QuantumKinematics.renyiCollisionEntropyNormalized(new int[]{}), 1e-9);
        assertEquals(0.0, QuantumKinematics.renyiCollisionEntropyNormalized(new int[]{5, 0, 0}), 1e-9);
        assertEquals(1.0, QuantumKinematics.renyiCollisionEntropyNormalized(new int[]{1, 1, 1, 1}), 1e-9);
        double skewed = QuantumKinematics.renyiCollisionEntropyNormalized(new int[]{8, 1, 1, 0});
        assertTrue(skewed > 0.0 && skewed < 0.7, "Skewed distribution should have moderate entropy: " + skewed);

        double mm = QuantumKinematics.millerMadowShannonBits(new int[]{1, 1, 1, 1});
        assertTrue(mm > 2.0, "Miller-Madow should add positive small-N bias correction over log2(4)=2.0");
    }

    @Test
    void quantumJsDivergenceAndSchnakenbergEntropyProduction() {
        int[][] empty = new int[4][4];
        assertEquals(0.0, QuantumKinematics.quantumJsDivergence(empty), 1e-9);
        assertEquals(0.0, QuantumKinematics.schnakenbergEntropyProductionPerStep(empty, 4), 1e-9);

        // Symmetric equilibrium (back-and-forth between base and structure) -> σ_step = 0
        int[][] symmetric = new int[3][3];
        symmetric[0][1] = 3;
        symmetric[1][0] = 3;
        assertEquals(0.0, QuantumKinematics.schnakenbergEntropyProductionPerStep(symmetric, 6), 1e-9);

        // Directed 5-type seed-cracker cycle: 0->1->2->3->4
        int[][] directed = new int[5][5];
        directed[0][1] = 1;
        directed[1][2] = 1;
        directed[2][3] = 1;
        directed[3][4] = 1;
        double sigma = QuantumKinematics.schnakenbergEntropyProductionPerStep(directed, 4);
        double qjsd = QuantumKinematics.quantumJsDivergence(directed);
        assertTrue(sigma > 0.5, "Directed cycle breaks detailed balance: σ=" + sigma);
        assertTrue(qjsd > 0.0 && qjsd <= 1.0, "QJSD must lie in (0, 1]: " + qjsd);
    }

    @Test
    void taMsdAlphaVacfAndCircularRayleighStatistics() {
        // Straight highway trajectory -> α ≈ 2.0, c₁ = 1.0, R̄ = 1.0
        double[] xs = {0, 400, 800, 1200, 1600, 2000, 2400, 2800};
        double[] zs = {0, 0, 0, 0, 0, 0, 0, 0};
        double alpha = QuantumKinematics.anomalousDiffusionAlpha(xs, zs, xs.length);
        double vacf = QuantumKinematics.lag1VelocityAutocorrelation(xs, zs, xs.length);
        double rBar = QuantumKinematics.circularMeanResultantLength(xs, zs, xs.length);
        double pVal = QuantumKinematics.rayleighPValue(rBar, xs.length - 2);

        assertEquals(2.0, alpha, 0.05);
        assertEquals(1.0, vacf, 1e-6);
        assertEquals(1.0, rBar, 1e-6);
        assertTrue(pVal < 0.05);

        // Too-small N returns NaN safely (never crashes or emits infinity)
        assertTrue(Double.isNaN(QuantumKinematics.anomalousDiffusionAlpha(new double[]{0, 10, 20}, new double[]{0, 0, 0}, 3)));
    }

    @Test
    void deterministicDiscreteLaplacePreventsAveragingAttacks() {
        byte[] key = new byte[32];
        new Random(42L).nextBytes(key);

        int first = QuantumKinematics.sampleDeterministicDiscreteLaplace(key, "world:12:-34:x", 18.0, 40);
        for (int i = 0; i < 20; i++) {
            assertEquals(first, QuantumKinematics.sampleDeterministicDiscreteLaplace(key, "world:12:-34:x", 18.0, 40));
        }

        int nonZero = 0;
        for (int i = 0; i < 100; i++) {
            int sample = QuantumKinematics.sampleDeterministicDiscreteLaplace(key, "world:cell:" + i, 18.0, 40);
            assertTrue(sample >= -40 && sample <= 40, "Must respect clamp: " + sample);
            if (sample != 0) nonZero++;
        }
        assertTrue(nonZero > 70, "Discrete Laplace(b=18) should spread across non-zero integers: " + nonZero);
    }

    @Test
    void seedManagerUsesJava25HkdfSha512WithDomainSeparation() {
        SeedManager sm = new SeedManager();
        assertTrue(sm.isHkdfSha512Active(), "JDK 25 JEP 510 HKDF-SHA512 should be active");
        byte[] k1 = sm.derivePostQuantumSubkey("domain-alpha");
        byte[] k2 = sm.derivePostQuantumSubkey("domain-beta");
        byte[] k1Again = sm.derivePostQuantumSubkey("domain-alpha");

        assertEquals(32, k1.length);
        assertArrayEquals(k1, k1Again);
        assertFalse(Arrays.equals(k1, k2));
    }

    @Test
    void antiEspV2QuantizedHealthAttributesAndElytraDamagePreservation() {
        // Zero-oracle quantized buckets
        assertEquals(20.0f, AntiEspInterceptor.maskOtherPlayerHealth(18.5f, true));
        assertEquals(14.0f, AntiEspInterceptor.maskOtherPlayerHealth(11.0f, true));
        assertEquals(8.0f, AntiEspInterceptor.maskOtherPlayerHealth(4.5f, true));
        assertNull(AntiEspInterceptor.maskOtherPlayerHealth(0.0f, true));
        assertNull(AntiEspInterceptor.maskOtherPlayerHealth(-1.0f, true));
        assertNull(AntiEspInterceptor.maskOtherPlayerHealth(Float.NaN, true));

        // Expanded combat attributes
        assertTrue(AntiEspInterceptor.isSensitivePlayerAttributeKey("minecraft:attack_damage"));
        assertTrue(AntiEspInterceptor.isSensitivePlayerAttributeKey("minecraft:attack_speed"));
        assertTrue(AntiEspInterceptor.isSensitivePlayerAttributeKey("minecraft:luck"));
        assertFalse(AntiEspInterceptor.isSensitivePlayerAttributeKey("minecraft:movement_speed"));

        // Elytra damage preservation vs normal equipment damage stripping
        PatchableComponentMap elytraMap = new PatchableComponentMap(StaticComponentMap.EMPTY);
        elytraMap.set(ComponentTypes.DAMAGE, 431);
        assertFalse(AntiEspInterceptor.scrubEquipmentComponents(elytraMap, false, true));
        assertTrue(elytraMap.has(ComponentTypes.DAMAGE), "Broken-elytra damage must be preserved");

        PatchableComponentMap swordMap = new PatchableComponentMap(StaticComponentMap.EMPTY);
        swordMap.set(ComponentTypes.DAMAGE, 120);
        assertTrue(AntiEspInterceptor.scrubEquipmentComponents(swordMap, false, false));
        assertFalse(swordMap.has(ComponentTypes.DAMAGE), "Non-elytra damage must be stripped");
    }

    @Test
    void slowStealthySeedCrackerCaughtByTimeInvariantQuantumPhysics() {
        // 500 trials of a stealthy seed-cracker spacing visits 20 minutes apart across 5 distinct liftable structures
        String[] types = {"desert_pyramid", "jungle_pyramid", "igloo", "swamp_hut", "pillager_outpost"};
        Random rng = new Random(20261230L);
        int caught = 0;
        int trials = 500;

        for (int t = 0; t < trials; t++) {
            List<VisitSample> visits = new ArrayList<>();
            int x = 0;
            int z = 0;
            long ts = 1_000_000L;
            double heading = rng.nextDouble() * Math.PI * 2.0;
            for (int i = 0; i < 5; i++) {
                // Deliberate non-highway turns + 20-minute spacing (rate = 0.06/min -> temporal component = 0)
                heading += (i % 2 == 0 ? 1 : -1) * (Math.PI * 0.55 + rng.nextDouble() * 0.5);
                x += (int) (Math.cos(heading) * 600);
                z += (int) (Math.sin(heading) * 600);
                ts += 20L * 60L * 1000L;
                visits.add(new VisitSample(ts, types[i], x, z, 9.0, 9.0, 9.0));
            }
            var eval = StructureReconMonitor.evaluateVisits(visits, 0, 0);
            var qp = StructureReconMonitor.evaluateQuantumPhysics(visits, eval, 0);
            if (eval.tier() == ReconTier.SUSPICIOUS) {
                caught++;
                assertEquals(ConfidenceBand.CRITICAL, qp.confidenceBand());
                assertTrue(qp.touchAndGoSignature());
                assertTrue(qp.narrative().contains("High-likelihood seed recon"));
            }
        }
        double tpr = (caught * 100.0) / trials;
        assertTrue(tpr >= 90.0, "Slow stealthy SeedCrackerX TPR should be >=90%, got " + tpr + "%");
    }

    @Test
    void antiEspStealthJitterEliminatesFixedHealthAndEffectFingerprints() {
        // Potion durations must be deterministic per (entityId, effectId), stay in [220, 960],
        // and vary across entities/effects instead of broadcasting a constant 200 ticks.
        int d1 = AntiEspInterceptor.maskEffectDurationTicks(101, 5, 1800);
        assertEquals(d1, AntiEspInterceptor.maskEffectDurationTicks(101, 5, 600));
        assertTrue(d1 >= 220 && d1 <= 960, "Duration out of plausible range: " + d1);
        int d2 = AntiEspInterceptor.maskEffectDurationTicks(102, 5, 1800);
        int d3 = AntiEspInterceptor.maskEffectDurationTicks(101, 1, 1800);
        assertTrue(d1 != d2 || d1 != d3, "Durations should vary across entities/effects");
        assertEquals(0, AntiEspInterceptor.maskEffectDurationTicks(101, 5, 0));
        assertEquals(-1, AntiEspInterceptor.maskEffectDurationTicks(101, 5, -1));

        // Per-entity quantized health must preserve death state and avoid universal {20, 14, 8} tells.
        assertNull(AntiEspInterceptor.maskOtherPlayerHealth(0.0f, true, 101));
        assertNull(AntiEspInterceptor.maskOtherPlayerHealth(-1.0f, true, 101));
        java.util.Set<Float> midValues = new java.util.HashSet<>();
        for (int entityId = 1; entityId <= 40; entityId++) {
            Float m = AntiEspInterceptor.maskOtherPlayerHealth(11.0f, true, entityId);
            if (m != null) {
                assertTrue(m >= 13.0f && m <= 15.5f, "Mid bucket out of range: " + m);
                midValues.add(m);
            }
        }
        assertTrue(midValues.size() >= 3, "Per-entity jitter should spread mid-health buckets: " + midValues);
    }

    @Test
    void quantumKinematicsGuardsJaggedMatricesAndNonFiniteInputs() {
        int[][] jagged = new int[][] { new int[] { 0, 2 }, null, new int[] { 1 } };
        assertEquals(0.0, QuantumKinematics.schnakenbergEntropyProductionPerStep(jagged, 3), 1e-9);
        assertTrue(QuantumKinematics.quantumJsDivergence(jagged) >= 0.0);

        assertEquals(1.0, QuantumKinematics.rayleighPValue(Double.NaN, 10), 1e-9);
        assertEquals(1.0, QuantumKinematics.rayleighPValue(Double.POSITIVE_INFINITY, 10), 1e-9);

        byte[] key = new byte[32];
        assertEquals(0, QuantumKinematics.sampleDeterministicDiscreteLaplace(key, "ctx", Double.NaN, 40));
        assertEquals(0, QuantumKinematics.sampleDeterministicDiscreteLaplace(key, "ctx", Double.POSITIVE_INFINITY, 40));
        int largeScale = QuantumKinematics.sampleDeterministicDiscreteLaplace(key, "ctx", 1e9, 40);
        assertTrue(largeScale >= -40 && largeScale <= 40);
    }
}
