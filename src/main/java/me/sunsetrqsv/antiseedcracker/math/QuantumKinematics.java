package me.sunsetrqsv.antiseedcracker.math;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Pure Java 25 quantum-inspired information theory, non-equilibrium statistical physics,
 * and discrete differential privacy engine for AntiSeedCracker.
 *
 * <p>All methods are stateless, thread/Folia-safe, NaN-guarded for small sample sizes
 * ({@code N = 4..20}), and run in sub-millisecond time with zero external dependencies.
 */
public final class QuantumKinematics {

    private static final double LN2 = Math.log(2.0);
    private static final double EPS = 1e-12;
    private static final int    MAX_JACOBI_SWEEPS = 32;

    private static final ThreadLocal<MessageDigest> SHA3_256 = ThreadLocal.withInitial(() -> {
        try {
            return MessageDigest.getInstance("SHA3-256");
        } catch (NoSuchAlgorithmException e) {
            try {
                return MessageDigest.getInstance("SHA-256");
            } catch (NoSuchAlgorithmException ex) {
                throw new IllegalStateException("No SHA3-256 or SHA-256 digest available", ex);
            }
        }
    });

    private QuantumKinematics() {}

    /**
     * Normalized Rényi-2 collision entropy {@code η₂ = H₂(p) / log₂(K) ∈ [0, 1]}.
     *
     * <p>Avoids {@code log(0)} singularities and small-sample variance blowup on {@code N = 4..20}.
     * Returns {@code 0.0} when fewer than 2 categories have observations or {@code total < 2}.
     */
    public static double renyiCollisionEntropyNormalized(int[] counts) {
        if (counts == null || counts.length < 2) return 0.0;
        int total = 0;
        for (int c : counts) {
            if (c > 0) total += c;
        }
        if (total < 2) return 0.0;

        double sumSq = 0.0;
        for (int c : counts) {
            if (c > 0) {
                double p = (double) c / total;
                sumSq += p * p;
            }
        }
        if (sumSq <= EPS || sumSq >= 1.0 - EPS) return 0.0;
        double h2 = -Math.log(sumSq) / LN2;
        double maxH = Math.log(counts.length) / LN2;
        return clamp01(h2 / maxH);
    }

    /**
     * Miller-Madow bias-corrected discrete Shannon entropy in bits:
     * {@code H_MM = H_1^MLE + (K_+ - 1) / (2 * N * ln 2)}.
     */
    public static double millerMadowShannonBits(int[] counts) {
        if (counts == null || counts.length == 0) return 0.0;
        int total = 0;
        int nonZero = 0;
        for (int c : counts) {
            if (c > 0) {
                total += c;
                nonZero++;
            }
        }
        if (total <= 1 || nonZero <= 1) return 0.0;

        double h = 0.0;
        for (int c : counts) {
            if (c > 0) {
                double p = (double) c / total;
                h -= p * (Math.log(p) / LN2);
            }
        }
        double correction = (nonZero - 1.0) / (2.0 * total * LN2);
        return Math.max(0.0, h + correction);
    }

    /**
     * Step-normalized Schnakenberg non-equilibrium entropy production rate:
     * {@code σ_step = (1 / (N - 1)) * Σ_{i<j} (n_ij - n_ji) * ln((n_ij + 0.5) / (n_ji + 0.5)) >= 0}.
     *
     * <p>Time-invariant: catches slow/stealthy seed-crackers who deliberately wait 20-30 minutes
     * between structures while breaking detailed balance across distinct structure types.
     */
    public static double schnakenbergEntropyProductionPerStep(int[][] transitionCounts, int totalSteps) {
        if (transitionCounts == null || totalSteps <= 0) return 0.0;
        int k = transitionCounts.length;
        double sum = 0.0;
        for (int i = 0; i < k; i++) {
            int[] row = transitionCounts[i];
            if (row == null || row.length < k) continue;
            for (int j = i + 1; j < k; j++) {
                int[] colRow = transitionCounts[j];
                if (colRow == null || colRow.length <= i) continue;
                int nij = Math.max(0, row[j]);
                int nji = Math.max(0, colRow[i]);
                if (nij == nji) continue;
                double diff = nij - nji;
                double ratio = (nij + 0.5) / (nji + 0.5);
                sum += diff * Math.log(ratio);
            }
        }
        return Math.max(0.0, sum / totalSteps);
    }

    /**
     * Quantum Jensen-Shannon Divergence {@code D_QJS(ρ, σ) ∈ [0, 1]} between the player's
     * symmetrized transition-graph Laplacian density matrix {@code ρ = L / Tr(L)} and the
     * maximally mixed equilibrium density matrix {@code σ = I / K}.
     *
     * <p>Uses cyclic Jacobi eigendecomposition on {@code K <= 8} symmetric PSD matrices
     * (sub-3µs runtime, zero external dependencies). Returns {@code 0.0} when {@code Tr(L) == 0}.
     */
    public static double quantumJsDivergence(int[][] transitionCounts) {
        if (transitionCounts == null || transitionCounts.length < 2) return 0.0;
        int k = Math.min(transitionCounts.length, 8);

        double[][] sym = new double[k][k];
        double[] deg = new double[k];
        double trace = 0.0;

        for (int i = 0; i < k; i++) {
            int[] rowI = transitionCounts[i];
            if (rowI == null) continue;
            for (int j = i + 1; j < k; j++) {
                int[] rowJ = transitionCounts[j];
                int cIJ = (j < rowI.length) ? Math.max(0, rowI[j]) : 0;
                int cJI = (rowJ != null && i < rowJ.length) ? Math.max(0, rowJ[i]) : 0;
                double w = 0.5 * (cIJ + cJI);
                if (w > 0.0) {
                    sym[i][j] = w;
                    sym[j][i] = w;
                    deg[i] += w;
                    deg[j] += w;
                }
            }
        }
        for (int i = 0; i < k; i++) {
            trace += deg[i];
        }
        if (trace <= EPS) return 0.0;

        // Build ρ = L / Tr(L) and μ = 0.5 * (ρ + I/K)
        double[][] rho = new double[k][k];
        double[][] mid = new double[k][k];
        double invK = 1.0 / k;
        for (int i = 0; i < k; i++) {
            for (int j = 0; j < k; j++) {
                double lVal = (i == j) ? deg[i] : -sym[i][j];
                double rVal = lVal / trace;
                rho[i][j] = rVal;
                mid[i][j] = 0.5 * (rVal + (i == j ? invK : 0.0));
            }
        }

        double sRho = vonNeumannEntropyBits(jacobiEigenvalues(rho));
        double sMid = vonNeumannEntropyBits(jacobiEigenvalues(mid));
        double sSigma = Math.log(k) / LN2;
        double qjsd = sMid - 0.5 * sRho - 0.5 * sSigma;
        return clamp01(qjsd);
    }

    /**
     * Short-lag Time-Averaged Mean Squared Displacement (TA-MSD) anomalous diffusion exponent
     * {@code α ∈ [0, ~2.5]}. {@code α < 1} = subdiffusive (base camping), {@code α ≈ 1} = Brownian,
     * {@code 1 < α < 2} = superdiffusive / Lévy flight, {@code α ≈ 2} = ballistic highway/boat.
     *
     * <p>Returns {@code Double.NaN} when {@code count < 6} or degenerate.
     */
    public static double anomalousDiffusionAlpha(double[] xs, double[] zs, int count) {
        if (xs == null || zs == null || count < 6 || xs.length < count || zs.length < count) {
            return Double.NaN;
        }
        int kMax = Math.min(4, count / 3);
        if (kMax < 2) return Double.NaN;

        double[] logTau = new double[kMax];
        double[] logMsd = new double[kMax];
        int valid = 0;

        for (int tau = 1; tau <= kMax; tau++) {
            double sumSq = 0.0;
            int n = count - tau;
            for (int i = 0; i < n; i++) {
                double dx = xs[i + tau] - xs[i];
                double dz = zs[i + tau] - zs[i];
                sumSq += dx * dx + dz * dz;
            }
            double msd = sumSq / n;
            if (msd > 1e-9) {
                logTau[valid] = Math.log(tau);
                logMsd[valid] = Math.log(msd);
                valid++;
            }
        }
        if (valid < 2) return Double.NaN;

        double meanX = 0.0;
        double meanY = 0.0;
        for (int i = 0; i < valid; i++) {
            meanX += logTau[i];
            meanY += logMsd[i];
        }
        meanX /= valid;
        meanY /= valid;

        double num = 0.0;
        double den = 0.0;
        for (int i = 0; i < valid; i++) {
            double dx = logTau[i] - meanX;
            num += dx * (logMsd[i] - meanY);
            den += dx * dx;
        }
        if (den <= EPS) return Double.NaN;
        return Math.max(0.0, Math.min(3.0, num / den));
    }

    /**
     * Lag-1 cosine velocity autocorrelation {@code c₁ ∈ [-1, 1]} (speed-invariant, stable for {@code N >= 4}).
     * {@code c₁ >= 0.80} indicates ballistic linear travel; {@code c₁ < 0} indicates backtracking.
     */
    public static double lag1VelocityAutocorrelation(double[] xs, double[] zs, int count) {
        if (xs == null || zs == null || count < 3 || xs.length < count || zs.length < count) {
            return 0.0;
        }
        double num = 0.0;
        double den = 0.0;
        for (int i = 0; i < count - 2; i++) {
            double v1x = xs[i + 1] - xs[i];
            double v1z = zs[i + 1] - zs[i];
            double v2x = xs[i + 2] - xs[i + 1];
            double v2z = zs[i + 2] - zs[i + 1];
            double n1 = Math.hypot(v1x, v1z);
            double n2 = Math.hypot(v2x, v2z);
            if (n1 < 1e-6 || n2 < 1e-6) continue;
            num += (v1x * v2x + v1z * v2z);
            den += n1 * n2;
        }
        if (den <= EPS) return 0.0;
        return Math.max(-1.0, Math.min(1.0, num / den));
    }

    /**
     * Circular mean resultant length {@code R̄ ∈ [0, 1]} of turning angles along a trajectory.
     * {@code R̄ ≈ 1.0} on straight highways/ocean boating; {@code R̄ ≈ 0.0} on isotropic walks.
     */
    public static double circularMeanResultantLength(double[] xs, double[] zs, int count) {
        if (xs == null || zs == null || count < 4 || xs.length < count || zs.length < count) {
            return 0.0;
        }
        double sumCos = 0.0;
        double sumSin = 0.0;
        int valid = 0;
        for (int i = 0; i < count - 2; i++) {
            double dx1 = xs[i + 1] - xs[i];
            double dz1 = zs[i + 1] - zs[i];
            double dx2 = xs[i + 2] - xs[i + 1];
            double dz2 = zs[i + 2] - zs[i + 1];
            if (Math.hypot(dx1, dz1) < 1e-6 || Math.hypot(dx2, dz2) < 1e-6) continue;
            double dTheta = Math.atan2(dz2, dx2) - Math.atan2(dz1, dx1);
            sumCos += Math.cos(dTheta);
            sumSin += Math.sin(dTheta);
            valid++;
        }
        if (valid == 0) return 0.0;
        return clamp01(Math.hypot(sumCos, sumSin) / valid);
    }

    /**
     * Small-sample Rayleigh test p-value for circular uniformity of turning angles.
     */
    public static double rayleighPValue(double rBar, int turningCount) {
        if (turningCount < 4 || !Double.isFinite(rBar)) return 1.0;
        double r = clamp01(rBar);
        double z = turningCount * r * r;
        double m = turningCount;
        double term1 = (2.0 * z - z * z) / (4.0 * m);
        double term2 = (24.0 * z - 132.0 * z * z + 76.0 * z * z * z - 9.0 * z * z * z * z) / (288.0 * m * m);
        double p = Math.exp(-z) * (1.0 + term1 - term2);
        return clamp01(p);
    }

    /**
     * Deterministic Two-Sided Geometric (Discrete Laplace) {@code (ε, 0)}-Differential Privacy
     * integer offset {@code Z = G₁ - G₂} derived from a keyed SHA3-256 PRF.
     *
     * <p>Because the noise is keyed to {@code (key, context)}, repeated identical queries produce
     * the exact same offset and <b>cannot be averaged down</b> by {@code 1/M} statistical attacks.
     *
     * @param key      server secret key bytes
     * @param context  domain + spatial identifier (e.g., world + stronghold cell)
     * @param scaleB   discrete Laplace scale {@code b = Δ / ε > 0}
     * @param maxClamp maximum absolute clamp to preserve gameplay usability
     */
    public static int sampleDeterministicDiscreteLaplace(byte[] key, String context, double scaleB, int maxClamp) {
        if (!Double.isFinite(scaleB) || scaleB <= EPS || maxClamp <= 0) return 0;

        byte[] digest = keyedSha3(key, "dp-laplace:" + (context != null ? context : ""));
        double u1 = bytesToUnitUniform(digest, 0);
        double u2 = bytesToUnitUniform(digest, 8);

        // Inverse-CDF geometric sampler with ln(1 - p) = -1 / scaleB (avoids cancellation for large scaleB).
        double negScale = -scaleB;
        int g1 = (int) Math.min(maxClamp * 2L, (long) Math.floor(Math.log(1.0 - u1) * negScale));
        int g2 = (int) Math.min(maxClamp * 2L, (long) Math.floor(Math.log(1.0 - u2) * negScale));
        int z = g1 - g2;
        return Math.max(-maxClamp, Math.min(maxClamp, z));
    }

    static double[] jacobiEigenvalues(double[][] matrix) {
        int n = matrix.length;
        if (n == 0) return new double[0];
        if (n == 1) return new double[]{Math.max(0.0, matrix[0][0])};
        double[][] a = new double[n][n];
        for (int i = 0; i < n; i++) {
            System.arraycopy(matrix[i], 0, a[i], 0, n);
        }
        for (int sweep = 0; sweep < MAX_JACOBI_SWEEPS; sweep++) {
            double maxOff = 0.0;
            int p = 0;
            int q = 1;
            for (int i = 0; i < n; i++) {
                for (int j = i + 1; j < n; j++) {
                    double v = Math.abs(a[i][j]);
                    if (v > maxOff) {
                        maxOff = v;
                        p = i;
                        q = j;
                    }
                }
            }
            if (maxOff < 1e-11) break;

            double app = a[p][p];
            double aqq = a[q][q];
            double apq = a[p][q];
            double tau = (aqq - app) / (2.0 * apq);
            double t = (tau >= 0.0)
                    ? 1.0 / (tau + Math.sqrt(1.0 + tau * tau))
                    : -1.0 / (-tau + Math.sqrt(1.0 + tau * tau));
            double c = 1.0 / Math.sqrt(1.0 + t * t);
            double s = t * c;

            a[p][p] = app - t * apq;
            a[q][q] = aqq + t * apq;
            a[p][q] = 0.0;
            a[q][p] = 0.0;

            for (int r = 0; r < n; r++) {
                if (r == p || r == q) continue;
                double arp = a[r][p];
                double arq = a[r][q];
                a[r][p] = c * arp - s * arq;
                a[p][r] = a[r][p];
                a[r][q] = s * arp + c * arq;
                a[q][r] = a[r][q];
            }
        }
        double[] evals = new double[n];
        for (int i = 0; i < n; i++) {
            evals[i] = Math.max(0.0, a[i][i]);
        }
        return evals;
    }

    private static double vonNeumannEntropyBits(double[] eigenvalues) {
        double sum = 0.0;
        for (double lam : eigenvalues) {
            if (lam > EPS) sum += lam;
        }
        if (sum <= EPS) return 0.0;
        double h = 0.0;
        for (double lam : eigenvalues) {
            if (lam > EPS) {
                double p = lam / sum;
                h -= p * (Math.log(p) / LN2);
            }
        }
        return Math.max(0.0, h);
    }

    private static byte[] keyedSha3(byte[] key, String context) {
        MessageDigest md = SHA3_256.get();
        md.reset();
        if (key != null && key.length > 0) {
            updateIntBigEndian(md, key.length);
            md.update(key);
        }
        byte[] ctx = context.getBytes(StandardCharsets.UTF_8);
        updateIntBigEndian(md, ctx.length);
        md.update(ctx);
        return md.digest();
    }

    private static void updateIntBigEndian(MessageDigest md, int v) {
        md.update((byte) (v >>> 24));
        md.update((byte) (v >>> 16));
        md.update((byte) (v >>> 8));
        md.update((byte) v);
    }

    private static double bytesToUnitUniform(byte[] bytes, int offset) {
        long raw = ((bytes[offset] & 0xFFL) << 56)
                | ((bytes[offset + 1] & 0xFFL) << 48)
                | ((bytes[offset + 2] & 0xFFL) << 40)
                | ((bytes[offset + 3] & 0xFFL) << 32)
                | ((bytes[offset + 4] & 0xFFL) << 24)
                | ((bytes[offset + 5] & 0xFFL) << 16)
                | ((bytes[offset + 6] & 0xFFL) << 8)
                | (bytes[offset + 7] & 0xFFL);
        long bits = raw >>> 11; // 53-bit IEEE mantissa
        double u = bits * (1.0 / (1L << 53));
        return Math.min(1.0 - 1e-12, Math.max(1e-12, u));
    }

    private static double clamp01(double v) {
        if (Double.isNaN(v) || v <= 0.0) return 0.0;
        return Math.min(1.0, v);
    }
}
