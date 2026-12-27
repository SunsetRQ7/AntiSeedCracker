package me.sunsetrqsv.antiseedcracker.security;

import me.sunsetrqsv.antiseedcracker.packets.EnchantmentPacketInterceptor;
import me.sunsetrqsv.antiseedcracker.seed.SeedManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.UUID;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Empirical cryptographic strength proof for AntiSeedCracker v6.0.0.
 *
 * <p>Verifies Strict Avalanche Criterion (SAC), monobit uniformity, byte-lane chi-square
 * distribution, bit independence (BIC), birthday collision resistance, and cross-server key
 * isolation on {@link SeedManager} (HMAC-SHA256) and {@link EnchantmentPacketInterceptor#maskEnchantSeed}.
 */
class CryptoSecurityEmpiricalTest {

    private static final byte[] DETERMINISTIC_KEY = HexFormat.of().parseHex(
            "a5c60000202612270123456789abcdefdeadbeefcafebabe0011223344556677");

    private static SeedManager deterministicManager(Path tempDir) throws IOException {
        Files.write(tempDir.resolve("secret.key"), DETERMINISTIC_KEY);
        return new SeedManager(tempDir.toFile(), null);
    }

    @Test
    void seedManagerSatisfiesStrictAvalancheCriterion(@TempDir Path tempDir) throws IOException {
        SeedManager sm = deterministicManager(tempDir);
        UUID dummy = new UUID(0L, 0L);
        SplittableRandom rng = new SplittableRandom(0xA5C6_0000_0001L);

        final int baseCount = 128;
        final int inputBits = 64;
        final int totalPairs = baseCount * inputBits;
        int[] bitFlipCounts = new int[64];
        long totalFlippedBits = 0L;

        for (int i = 0; i < baseCount; i++) {
            long baseVal = rng.nextLong();
            long y0 = sm.getOrCreateFakeSeed(dummy, true, "sac_" + Long.toUnsignedString(baseVal, 16));
            for (int bit = 0; bit < inputBits; bit++) {
                long flipped = baseVal ^ (1L << bit);
                long y1 = sm.getOrCreateFakeSeed(dummy, true, "sac_" + Long.toUnsignedString(flipped, 16));
                long diff = y0 ^ y1;
                totalFlippedBits += Long.bitCount(diff);
                for (int outBit = 0; outBit < 64; outBit++) {
                    if (((diff >>> outBit) & 1L) != 0L) {
                        bitFlipCounts[outBit]++;
                    }
                }
            }
        }

        double globalFlipRate = (double) totalFlippedBits / (totalPairs * 64.0);
        assertTrue(globalFlipRate >= 0.494 && globalFlipRate <= 0.506,
                "Global SAC flip rate out of bounds: " + globalFlipRate);

        for (int outBit = 0; outBit < 64; outBit++) {
            double p = (double) bitFlipCounts[outBit] / totalPairs;
            assertTrue(p >= 0.475 && p <= 0.525,
                    "Output bit " + outBit + " violated SAC bound [0.475, 0.525]: p=" + p);
        }
    }

    @Test
    void seedManagerSatisfiesMonobitChiSquareAndCollisionResistance(@TempDir Path tempDir) throws IOException {
        SeedManager sm = deterministicManager(tempDir);
        UUID dummy = new UUID(0L, 0L);

        final int n = 16_384;
        long[] outputs = new long[n];
        int[] onesPerBit = new int[64];
        int[][] byteHist = new int[8][256];

        for (int i = 0; i < n; i++) {
            long v = sm.getOrCreateFakeSeed(dummy, true, "mv_world_" + i);
            outputs[i] = v;
            assertNotEquals((long) i, v, "Output must never equal raw sequential input");
            for (int b = 0; b < 64; b++) {
                if (((v >>> b) & 1L) != 0L) {
                    onesPerBit[b]++;
                }
            }
            for (int lane = 0; lane < 8; lane++) {
                int byteVal = (int) ((v >>> (lane * 8)) & 0xFFL);
                byteHist[lane][byteVal]++;
            }
        }

        // 1. Monobit test: mean = 8192, sigma = sqrt(16384 * 0.25) = 64 -> +/- 4.5 sigma = [7904, 8480]
        for (int b = 0; b < 64; b++) {
            assertTrue(onesPerBit[b] >= 7_904 && onesPerBit[b] <= 8_480,
                    "Monobit bias detected at bit " + b + ": ones=" + onesPerBit[b]);
        }

        // 2. Byte-lane Chi-Square test (df = 255, alpha = 0.001 critical value ~ 330.55)
        double expected = n / 256.0;
        for (int lane = 0; lane < 8; lane++) {
            double chiSq = 0.0;
            for (int bucket = 0; bucket < 256; bucket++) {
                double diff = byteHist[lane][bucket] - expected;
                chiSq += (diff * diff) / expected;
            }
            assertTrue(chiSq <= 335.0,
                    "Byte lane " + lane + " failed chi-square uniformity: chiSq=" + chiSq);
        }

        // 3. Bit Independence Criterion (BIC) on first 4,096 samples (SE = 1/64 = 0.0156 -> |r| < 0.08)
        final int bicN = 4_096;
        double maxCorr = 0.0;
        for (int i = 0; i < 64; i++) {
            for (int j = i + 1; j < 64; j++) {
                int c00 = 0, c01 = 0, c10 = 0, c11 = 0;
                for (int k = 0; k < bicN; k++) {
                    boolean bi = ((outputs[k] >>> i) & 1L) != 0L;
                    boolean bj = ((outputs[k] >>> j) & 1L) != 0L;
                    if (bi && bj) c11++;
                    else if (bi) c10++;
                    else if (bj) c01++;
                    else c00++;
                }
                double num = ((double) c11 * c00) - ((double) c10 * c01);
                double den = Math.sqrt((double) (c11 + c10) * (c01 + c00) * (c11 + c01) * (c10 + c00));
                double r = den > 0.0 ? Math.abs(num / den) : 0.0;
                if (r > maxCorr) maxCorr = r;
            }
        }
        assertTrue(maxCorr < 0.08, "Bit-pair correlation exceeded BIC threshold: max|r|=" + maxCorr);

        // 4. Zero birthday collisions across all 16,384 distinct worlds
        Arrays.sort(outputs);
        int collisions = 0;
        for (int i = 1; i < n; i++) {
            if (outputs[i] == outputs[i - 1]) {
                collisions++;
            }
        }
        assertEquals(0, collisions, "HMAC-SHA256 64-bit truncation produced unexpected collisions");
    }

    @Test
    void seedManagerCrossServerKeyIsolation() {
        SeedManager serverA = new SeedManager();
        SeedManager serverB = new SeedManager();
        UUID dummy = new UUID(0L, 0L);

        int totalBits = 0;
        final int trials = 256;
        for (int i = 0; i < trials; i++) {
            long a = serverA.getOrCreateFakeSeed(dummy, true, "world_" + i);
            long b = serverB.getOrCreateFakeSeed(dummy, true, "world_" + i);
            assertNotEquals(a, b, "Two independent servers must never derive identical stealth seeds");
            totalBits += Long.bitCount(a ^ b);
        }
        double meanHamming = (double) totalBits / (trials * 64.0);
        assertTrue(meanHamming >= 0.45 && meanHamming <= 0.55,
                "Cross-server Hamming distance out of expected [0.45, 0.55]: " + meanHamming);
    }

    @Test
    void maskEnchantSeedPreservesLowNibbleZeroAndUniformUpper12Bits() {
        long saltA = 0x1234_5678_9ABC_DEF0L;
        long saltB = 0xFEDC_BA98_7654_3210L;

        int[] upperBuckets = new int[4_096];
        int crossSaltHamming = 0;

        // Exhaustively verify all 65,536 possible 16-bit signed short values.
        for (int raw = Short.MIN_VALUE; raw <= Short.MAX_VALUE; raw++) {
            short rawShort = (short) raw;
            short maskedA = EnchantmentPacketInterceptor.maskEnchantSeed(rawShort, saltA);
            short maskedB = EnchantmentPacketInterceptor.maskEnchantSeed(rawShort, saltB);

            assertEquals(0, maskedA & 0x000F, "Lower 4 bits must be 0 to preserve vanilla xpSeed&~15 format");
            assertEquals(0, maskedB & 0x000F, "Lower 4 bits must be 0 for saltB");

            int bucket = (maskedA & 0xFFF0) >>> 4;
            upperBuckets[bucket]++;
            crossSaltHamming += Integer.bitCount((maskedA ^ maskedB) & 0xFFF0);
        }

        // Every single one of the 4,096 upper-12-bit buckets must be hit near expected 65536/4096 = 16.
        int minBucket = Integer.MAX_VALUE;
        int maxBucket = Integer.MIN_VALUE;
        for (int count : upperBuckets) {
            if (count < minBucket) minBucket = count;
            if (count > maxBucket) maxBucket = count;
        }
        assertTrue(minBucket >= 12 && maxBucket <= 20,
                "Upper 12-bit distribution skewed: min=" + minBucket + ", max=" + maxBucket);

        double crossSaltRate = (double) crossSaltHamming / (65_536.0 * 12.0);
        assertTrue(crossSaltRate >= 0.45 && crossSaltRate <= 0.55,
                "Cross-salt mask correlation too high: bitFlipRate=" + crossSaltRate);
    }
}
