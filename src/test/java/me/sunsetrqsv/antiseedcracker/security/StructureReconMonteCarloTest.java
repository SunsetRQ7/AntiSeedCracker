package me.sunsetrqsv.antiseedcracker.security;

import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor.ReconEvaluation;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor.ReconTier;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor.VisitSample;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.SplittableRandom;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 2,000-trial deterministic Monte Carlo proof of Recon Intelligence 2.0 statistical separation:
 * <ul>
 *   <li>500 Benign Elytra Highway trials -> FPR &le; 1.0%</li>
 *   <li>500 Benign Ocean Boating trials  -> FPR &le; 1.0%</li>
 *   <li>500 Benign End City Raiding trials -> FPR &le; 1.0%</li>
 *   <li>Combined 1,500 Benign trials -> FPR &le; 0.5%</li>
 *   <li>500 SeedCrackerX Multi-Type Zigzag Hopper trials -> TPR &ge; 98.0%</li>
 * </ul>
 */
class StructureReconMonteCarloTest {

    private static final long MONTE_CARLO_SEED = 0x5EED_2026_2000L;
    private static final long BASE_EPOCH_MS    = 1_750_000_000_000L;

    private static final String[] HIGHWAY_STRUCTURES = {
            "village", "desert_pyramid", "monument", "shipwreck", "pillager_outpost", "ruined_portal"
    };
    private static final String[] OCEAN_STRUCTURES = {
            "shipwreck", "ocean_ruin", "monument", "buried_treasure"
    };
    private static final String[] SEEDCRACKER_TARGETS = {
            "desert_pyramid", "igloo", "swamp_hut", "jungle_pyramid",
            "pillager_outpost", "monument", "abandoned_camp"
    };

    private static VisitSample sample(long ts, String canonical, int x, int z) {
        return new VisitSample(
                ts, canonical, x, z,
                StructureReconMonitor.liftableBitWeight(canonical),
                StructureReconMonitor.regularBitWeight(canonical),
                StructureReconMonitor.shannonBitWeight(canonical));
    }

    @Test
    @Timeout(value = 2, unit = TimeUnit.SECONDS)
    void monteCarlo2000TrialsProveLowFprAndHighTpr() {
        SplittableRandom rng = new SplittableRandom(MONTE_CARLO_SEED);

        int fpHighway = runBenignHighwayTrials(rng, 500);
        int fpOcean   = runBenignOceanTrials(rng, 500);
        int fpEndCity = runBenignEndCityTrials(rng, 500);
        int tpHopper  = runAttackHopperTrials(rng, 500);

        int combinedFp = fpHighway + fpOcean + fpEndCity;
        double fprHighway = (100.0 * fpHighway) / 500.0;
        double fprOcean   = (100.0 * fpOcean) / 500.0;
        double fprEndCity = (100.0 * fpEndCity) / 500.0;
        double fprTotal   = (100.0 * combinedFp) / 1500.0;
        double tprHopper  = (100.0 * tpHopper) / 500.0;

        System.out.printf(Locale.ROOT,
                "[Recon2.0 MonteCarlo] Highway FPR=%d/500 (%.2f%%) | Ocean FPR=%d/500 (%.2f%%) | "
                        + "EndCity FPR=%d/500 (%.2f%%) | Combined FPR=%d/1500 (%.2f%%) | "
                        + "SeedCrackerX Hopper TPR=%d/500 (%.2f%%)%n",
                fpHighway, fprHighway, fpOcean, fprOcean, fpEndCity, fprEndCity,
                combinedFp, fprTotal, tpHopper, tprHopper);

        assertTrue(fpHighway <= 5, "Elytra Highway FPR exceeded 1.0%: " + fpHighway + "/500");
        assertTrue(fpOcean <= 5, "Ocean Boating FPR exceeded 1.0%: " + fpOcean + "/500");
        assertTrue(fpEndCity <= 5, "End City Raiding FPR exceeded 1.0%: " + fpEndCity + "/500");
        assertTrue(combinedFp <= 7, "Combined Benign FPR exceeded 0.5%: " + combinedFp + "/1500");
        assertTrue(tpHopper >= 490, "SeedCrackerX Hopper TPR dropped below 98.0%: " + tpHopper + "/500");
    }

    private static int runBenignHighwayTrials(SplittableRandom rng, int trials) {
        int falsePositives = 0;
        for (int t = 0; t < trials; t++) {
            double baseAngle = rng.nextDouble() * 2.0 * Math.PI;
            int count = rng.nextInt(4, 8);
            List<VisitSample> visits = new ArrayList<>(count);
            double x = 0.0;
            double z = 0.0;
            long ts = BASE_EPOCH_MS;

            for (int i = 0; i < count; i++) {
                double stepAngle = baseAngle + rng.nextDouble(-0.18, 0.18); // +/- ~10 deg corridor
                double dist = rng.nextDouble(600.0, 1400.0);
                x += Math.cos(stepAngle) * dist;
                z += Math.sin(stepAngle) * dist;
                ts += rng.nextLong(60_000L, 180_000L);
                String type = HIGHWAY_STRUCTURES[rng.nextInt(HIGHWAY_STRUCTURES.length)];
                visits.add(sample(ts, type, (int) x, (int) z));
            }
            ReconEvaluation eval = StructureReconMonitor.evaluateVisits(visits, 0, 0);
            if (eval.tier() == ReconTier.SUSPICIOUS) {
                falsePositives++;
            }
        }
        return falsePositives;
    }

    private static int runBenignOceanTrials(SplittableRandom rng, int trials) {
        int falsePositives = 0;
        for (int t = 0; t < trials; t++) {
            double angle = rng.nextDouble() * 2.0 * Math.PI;
            int count = rng.nextInt(4, 8);
            List<VisitSample> visits = new ArrayList<>(count);
            double x = 0.0;
            double z = 0.0;
            long ts = BASE_EPOCH_MS;

            for (int i = 0; i < count; i++) {
                angle += rng.nextDouble(-0.5, 0.5);
                double dist = rng.nextDouble(250.0, 700.0);
                x += Math.cos(angle) * dist;
                z += Math.sin(angle) * dist;
                ts += rng.nextLong(90_000L, 240_000L); // natural looting dwell time
                String type = OCEAN_STRUCTURES[rng.nextInt(OCEAN_STRUCTURES.length)];
                visits.add(sample(ts, type, (int) x, (int) z));
            }
            ReconEvaluation eval = StructureReconMonitor.evaluateVisits(visits, 0, 0);
            if (eval.tier() == ReconTier.SUSPICIOUS) {
                falsePositives++;
            }
        }
        return falsePositives;
    }

    private static int runBenignEndCityTrials(SplittableRandom rng, int trials) {
        int falsePositives = 0;
        for (int t = 0; t < trials; t++) {
            int count = rng.nextInt(4, 9);
            List<VisitSample> visits = new ArrayList<>(count);
            double x = 1000.0;
            double z = 1000.0;
            long ts = BASE_EPOCH_MS;

            for (int i = 0; i < count; i++) {
                double angle = rng.nextDouble() * 2.0 * Math.PI;
                double dist = rng.nextDouble(300.0, 900.0);
                x += Math.cos(angle) * dist;
                z += Math.sin(angle) * dist;
                ts += rng.nextLong(120_000L, 300_000L);
                visits.add(sample(ts, "end_city", (int) x, (int) z));
            }
            ReconEvaluation eval = StructureReconMonitor.evaluateVisits(visits, 0, 0);
            if (eval.tier() == ReconTier.SUSPICIOUS) {
                falsePositives++;
            }
        }
        return falsePositives;
    }

    private static int runAttackHopperTrials(SplittableRandom rng, int trials) {
        int truePositives = 0;
        for (int t = 0; t < trials; t++) {
            // Shuffle distinct SeedCrackerX targets and visit 5..6 distinct types in a zigzag pattern.
            String[] pool = SEEDCRACKER_TARGETS.clone();
            for (int i = pool.length - 1; i > 0; i--) {
                int j = rng.nextInt(i + 1);
                String tmp = pool[i];
                pool[i] = pool[j];
                pool[j] = tmp;
            }
            int count = rng.nextInt(5, 7);
            List<VisitSample> visits = new ArrayList<>(count);
            double x = 0.0;
            double z = 0.0;
            double heading = rng.nextDouble() * 2.0 * Math.PI;
            long ts = BASE_EPOCH_MS;

            for (int i = 0; i < count; i++) {
                // Sharp cross-biome turns (85..155 deg) typical of hunting distinct structure types
                double turn = (rng.nextBoolean() ? 1.0 : -1.0) * rng.nextDouble(1.48, 2.70);
                heading += turn;
                double dist = rng.nextDouble(450.0, 1100.0);
                x += Math.cos(heading) * dist;
                z += Math.sin(heading) * dist;
                ts += rng.nextLong(60_000L, 140_000L);
                visits.add(sample(ts, pool[i], (int) x, (int) z));
            }
            ReconEvaluation eval = StructureReconMonitor.evaluateVisits(visits, 0, 0);
            if (eval.tier() == ReconTier.SUSPICIOUS) {
                truePositives++;
            }
        }
        return truePositives;
    }
}
