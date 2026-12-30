package me.sunsetrqsv.antiseedcracker.seed;

import org.bukkit.Location;
import org.bukkit.entity.Player;

import me.sunsetrqsv.antiseedcracker.math.QuantumKinematics;

import javax.crypto.KDF;
import javax.crypto.Mac;
import javax.crypto.spec.HKDFParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.security.MessageDigest;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Logger;

/**
 * Lock-free session seed state. Persists a 256-bit {@code secret.key} in the plugin data
 * folder and derives restart-stable HMAC-SHA256 stealth seeds per dimension group so:
 * <ul>
 *   <li>Vanilla triplets ({@code world}, {@code world_nether}, {@code world_the_end}) share
 *       the exact same fake {@code hashedSeed}, matching vanilla dimension parity.</li>
 *   <li>Independent Multiverse worlds ({@code resource}, {@code skyblock}) receive distinct
 *       restart-stable fake {@code hashedSeed} values, defeating multi-world fingerprinting.</li>
 *   <li>Fake stronghold and {@code /locate} coordinates are derived statelessly via a world-wide
 *       HMAC-SHA256 macro-cell lattice (uniform block-level {@code mod 16}, zero {@code (0,0)}
 *       clustering, persistent across relogs and server restarts, {@code O(1)} memory).</li>
 * </ul>
 * Hot Netty and region paths use lock-free map lookups and SplitMix64 / {@link ThreadLocalRandom}.
 */
public final class SeedManager {

    private static final int    MAX_CACHED_WORLD_GROUPS          = 256;
    private static final int    SECRET_KEY_BYTES                 = 32;
    private static final String SECRET_KEY_FILENAME              = "secret.key";
    private static final String HMAC_ALGORITHM                   = "HmacSHA256";

    private final ConcurrentHashMap<UUID, Long> playerSeeds = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, long[]> fakeStrongholds = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Long> groupStealthSeeds = new ConcurrentHashMap<>();

    private final byte[] secretKey;
    private final byte[] dpSubkey;
    private final boolean hkdfSha512Active;
    private final long sessionSalt;
    private final long stealthHashedSeed;

    public SeedManager() {
        this.secretKey = generateSecretBytes();
        this.hkdfSha512Active = probeHkdfSha512();
        this.dpSubkey = derivePostQuantumSubkey("dp-noise:v645");
        this.sessionSalt = deriveLong(secretKey, "session-salt");
        this.stealthHashedSeed = deriveLong(secretKey, "stealth-hashed-seed");
    }

    public SeedManager(File dataFolder, Logger logger) {
        this.secretKey = loadOrCreateSecretKey(dataFolder, logger);
        this.hkdfSha512Active = probeHkdfSha512();
        this.dpSubkey = derivePostQuantumSubkey("dp-noise:v645");
        this.sessionSalt = deriveLong(secretKey, "session-salt");
        this.stealthHashedSeed = deriveLong(secretKey, "stealth-hashed-seed");
    }

    private static byte[] loadOrCreateSecretKey(File dataFolder, Logger logger) {
        if (dataFolder == null) return generateSecretBytes();
        Path keyPath = dataFolder.toPath().resolve(SECRET_KEY_FILENAME);
        try {
            if (Files.isRegularFile(keyPath)) {
                byte[] existing = Files.readAllBytes(keyPath);
                if (existing.length == SECRET_KEY_BYTES) {
                    return existing;
                }
                if (logger != null) {
                    logger.warning("" + SECRET_KEY_FILENAME
                            + " had unexpected length (" + existing.length + " bytes); regenerating atomically.");
                }
            }
            Files.createDirectories(dataFolder.toPath());
            byte[] fresh = generateSecretBytes();
            Path tmp = Files.createTempFile(dataFolder.toPath(), "secret-", ".key.tmp");
            try {
                Files.write(tmp, fresh);
                restrictPermissions(tmp);
                try {
                    Files.move(tmp, keyPath,
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                            java.nio.file.StandardCopyOption.ATOMIC_MOVE);
                } catch (IOException atomicUnsupported) {
                    Files.move(tmp, keyPath, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
                restrictPermissions(keyPath);
            } catch (IOException moveErr) {
                Files.deleteIfExists(tmp);
                throw moveErr;
            }
            return fresh;
        } catch (IOException e) {
            if (logger != null) {
                logger.warning("Could not persist " + SECRET_KEY_FILENAME
                        + " (" + e.getMessage() + ") - using ephemeral boot key.");
            }
            return generateSecretBytes();
        }
    }

    private static void restrictPermissions(Path path) {
        try {
            Set<PosixFilePermission> ownerOnly = EnumSet.of(
                    PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE);
            Files.setPosixFilePermissions(path, ownerOnly);
        } catch (UnsupportedOperationException | IOException ignored) {
            // Windows / non-POSIX filesystems do not support POSIX file permissions.
        }
    }

    private static byte[] generateSecretBytes() {
        byte[] bytes = new byte[SECRET_KEY_BYTES];
        new SecureRandom().nextBytes(bytes);
        return bytes;
    }

    private static final ThreadLocal<Mac> THREAD_LOCAL_MAC = ThreadLocal.withInitial(() -> {
        try {
            return Mac.getInstance(HMAC_ALGORITHM);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 unavailable on JVM", e);
        }
    });

    private static byte[] deriveDigest(byte[] key, String label) {
        try {
            Mac mac = THREAD_LOCAL_MAC.get();
            mac.init(new SecretKeySpec(key, HMAC_ALGORITHM));
            return mac.doFinal(label.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 unavailable on JVM", e);
        }
    }

    private static long bigEndianLong(byte[] b, int off) {
        return ((long) (b[off]     & 0xFF) << 56)
             | ((long) (b[off + 1] & 0xFF) << 48)
             | ((long) (b[off + 2] & 0xFF) << 40)
             | ((long) (b[off + 3] & 0xFF) << 32)
             | ((long) (b[off + 4] & 0xFF) << 24)
             | ((long) (b[off + 5] & 0xFF) << 16)
             | ((long) (b[off + 6] & 0xFF) <<  8)
             | ((long) (b[off + 7] & 0xFF));
    }

    private static long deriveLong(byte[] key, String label) {
        return bigEndianLong(deriveDigest(key, label), 0);
    }

    /**
     * Normalizes a Bukkit world name or dimension key into its vanilla dimension-triplet group
     * (e.g., {@code world}, {@code world_nether}, and {@code world_the_end} all map to
     * {@code "world"}, while {@code resource} maps to {@code "resource"}).
     */
    public static String dimensionGroupKey(String worldName) {
        if (worldName == null) return "";
        String normalized = worldName.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) return "";
        if (normalized.equals("minecraft:overworld")
                || normalized.equals("minecraft:the_nether")
                || normalized.equals("minecraft:the_end")) {
            return "default";
        }
        if (normalized.endsWith("_the_end") && normalized.length() > "_the_end".length()) {
            return normalized.substring(0, normalized.length() - "_the_end".length());
        }
        if (normalized.endsWith("_nether") && normalized.length() > "_nether".length()) {
            return normalized.substring(0, normalized.length() - "_nether".length());
        }
        return normalized;
    }

    public long assignSeed(UUID uuid) {
        long seed = nextMixedLong();
        if (uuid != null) {
            playerSeeds.put(uuid, seed);
        }
        return seed;
    }

    /**
     * Returns a restart-stable fake hashed seed in stealth mode scoped to the world's dimension
     * group (vanilla Overworld/Nether/End triplets share one seed; independent Multiverse worlds
     * get distinct seeds), or a per-player seed when rotation is enabled.
     */
    public long getOrCreateFakeSeed(UUID uuid, boolean stealthStable, String worldName) {
        if (stealthStable) {
            String group = dimensionGroupKey(worldName);
            if (group.isEmpty()) {
                return stealthHashedSeed;
            }
            if (groupStealthSeeds.size() >= MAX_CACHED_WORLD_GROUPS && !groupStealthSeeds.containsKey(group)) {
                return deriveLong(secretKey, "stealth-hashed-seed:" + group);
            }
            return groupStealthSeeds.computeIfAbsent(
                    group, g -> deriveLong(secretKey, "stealth-hashed-seed:" + g));
        }
        if (uuid == null) {
            return nextMixedLong();
        }
        return playerSeeds.computeIfAbsent(uuid, k -> nextMixedLong());
    }

    public long getOrCreateFakeSeed(UUID uuid, boolean stealthStable) {
        return getOrCreateFakeSeed(uuid, stealthStable, null);
    }

    public long getOrCreateFakeSeed(UUID uuid) {
        return getOrCreateFakeSeed(uuid, false, null);
    }

    public long rotateSeed(UUID uuid) {
        return assignSeed(uuid);
    }

    public long generateEphemeralSeed() {
        return nextMixedLong();
    }


    private static boolean probeHkdfSha512() {
        try {
            KDF.getInstance("HKDF-SHA512");
            return true;
        } catch (GeneralSecurityException e) {
            return false;
        }
    }

    public boolean isHkdfSha512Active() {
        return hkdfSha512Active;
    }

    /**
     * Derives a 256-bit post-quantum / Grover-resistant (>=128-bit PQ security margin)
     * domain-separated subkey using Java 25 JEP 510 {@code HKDF-SHA512} (falling back to
     * keyed {@code SHA3-256} if the provider is unavailable).
     */
    public byte[] derivePostQuantumSubkey(String domain) {
        String safeDomain = "antiseedcracker:pq:" + (domain != null ? domain : "default");
        byte[] info = safeDomain.getBytes(StandardCharsets.UTF_8);
        if (hkdfSha512Active) {
            try {
                KDF hkdf = KDF.getInstance("HKDF-SHA512");
                byte[] salt = MessageDigest.getInstance("SHA3-256").digest(info);
                return hkdf.deriveData(
                        HKDFParameterSpec.ofExtract()
                                .addIKM(secretKey)
                                .addSalt(salt)
                                .thenExpand(info, 32));
            } catch (GeneralSecurityException ignored) {
                // Fall through to SHA3-256 keyed sponge derivation.
            }
        }
        try {
            MessageDigest sha3 = MessageDigest.getInstance("SHA3-256");
            sha3.update(secretKey);
            sha3.update(info);
            return sha3.digest();
        } catch (GeneralSecurityException e) {
            return deriveDigest(secretKey, safeDomain);
        }
    }

    /**
     * Returns a deterministic {@code (ε, 0)}-Differential Privacy discrete Laplace integer offset
     * keyed to the server's post-quantum DP subkey and spatial context, preventing {@code 1/M}
     * averaging attacks across repeated queries.
     */
    public int deriveDeterministicDpOffset(String context, double scaleB, int maxClamp) {
        return QuantumKinematics.sampleDeterministicDiscreteLaplace(dpSubkey, context, scaleB, maxClamp);
    }

    public long getSessionSalt() {
        return sessionSalt;
    }

    public void removePlayer(UUID uuid) {
        if (uuid == null) return;
        playerSeeds.remove(uuid);
        fakeStrongholds.remove(uuid);
    }

    /**
     * Sweeps any stale per-player entries that raced between an outbound Netty packet and
     * {@code PlayerQuitEvent}, preventing unbounded map growth over long server uptimes.
     */
    public void pruneOfflinePlayers(Set<UUID> onlineUuids) {
        if (onlineUuids == null) return;
        playerSeeds.keySet().removeIf(uid -> !onlineUuids.contains(uid));
        fakeStrongholds.keySet().removeIf(uid -> !onlineUuids.contains(uid));
    }

    /**
     * Stateless, restart- and relog-stable HMAC-SHA256 fake stronghold derivation on a world-wide
     * macro-cell lattice. Eliminates {@code (0,0)} clustering, mod-16 quantization, and relog
     * coordinate mutation while using {@code O(1)} memory.
     *
     * @return {@code int[]{x, y, z}}
     */
    public int[] deriveDeterministicFakeStronghold(UUID worldUid, int originX, int originZ,
                                                   int worldMinY, int worldMaxY,
                                                   int minDist, int maxDist) {
        int safeMin = (int) Math.max(64L, Math.min(29_999_983L, (long) minDist));
        int safeMax = (int) Math.max((long) safeMin + 1L, Math.min(29_999_984L, (long) maxDist));
        int cellSize = Math.max(1024, safeMax);
        long baseCellX = Math.floorDiv((long) originX, cellSize);
        long baseCellZ = Math.floorDiv((long) originZ, cellSize);
        String worldKey = worldUid != null ? worldUid.toString() : "default";

        int worldSpan = Math.max(1, worldMaxY - worldMinY);
        int minY = worldSpan <= 16 ? worldMinY : worldMinY + 8;
        int upperBound = worldSpan <= 16 ? worldMaxY : worldMaxY - 8;
        int maxY = Math.max(minY + 1, Math.min(upperBound, minY + 72));
        int yRange = Math.max(1, maxY - minY);
        double minAvoidDistSq = Math.pow(Math.max(32.0, safeMin * 0.25), 2.0);

        int[] best = null;
        double bestDistSq = Double.MAX_VALUE;

        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                long cx = baseCellX + dx;
                long cz = baseCellZ + dz;
                int[] cand = deriveCellPoint3D("fake-stronghold-v1", worldKey, cx, cz, cellSize, minY, yRange);
                double ddx = cand[0] - (double) originX;
                double ddz = cand[2] - (double) originZ;
                double distSq = ddx * ddx + ddz * ddz;
                if (distSq >= minAvoidDistSq && distSq < bestDistSq) {
                    bestDistSq = distSq;
                    best = cand;
                }
            }
        }
        if (best != null) {
            return best;
        }
        return deriveCellPoint3D("fake-stronghold-v1", worldKey, baseCellX + 2, baseCellZ, cellSize, minY, yRange);
    }

    /**
     * Stateless, restart- and relog-stable HMAC-SHA256 fake structure/biome/poi coordinate
     * derivation for {@code /locate}. Produces uniform block-level {@code (x, z)} coordinates
     * (no {@code mod 16} quantization) across the entire world with {@code O(1)} memory.
     *
     * @return {@code int[]{x, z}}
     */
    public int[] deriveDeterministicFakeStructure(UUID worldUid, String structureKey,
                                                  int originX, int originZ,
                                                  int minOffset, int maxOffset) {
        int safeMin = (int) Math.max(32L, Math.min(29_999_983L, (long) minOffset));
        int safeMax = (int) Math.max((long) safeMin + 1L, Math.min(29_999_984L, (long) maxOffset));
        int cellSize = Math.max(512, safeMax);
        long baseCellX = Math.floorDiv((long) originX, cellSize);
        long baseCellZ = Math.floorDiv((long) originZ, cellSize);
        String worldKey = worldUid != null ? worldUid.toString() : "default";
        String normKey = structureKey != null ? structureKey.toLowerCase(Locale.ROOT) : "stronghold";
        String domain = "fake-locate-v1:" + normKey;

        double minAvoidDistSq = Math.pow(Math.max(24.0, safeMin * 0.25), 2.0);
        int[] best = null;
        double bestDistSq = Double.MAX_VALUE;

        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                long cx = baseCellX + dx;
                long cz = baseCellZ + dz;
                int[] cand = deriveCellPoint2D(domain, worldKey, cx, cz, cellSize);
                double ddx = cand[0] - (double) originX;
                double ddz = cand[1] - (double) originZ;
                double distSq = ddx * ddx + ddz * ddz;
                if (distSq >= minAvoidDistSq && distSq < bestDistSq) {
                    bestDistSq = distSq;
                    best = cand;
                }
            }
        }
        if (best != null) {
            return best;
        }
        return deriveCellPoint2D(domain, worldKey, baseCellX + 2, baseCellZ, cellSize);
    }

    private int[] deriveCellPoint3D(String domain, String worldKey, long cellX, long cellZ,
                                    int cellSize, int minY, int yRange) {
        byte[] digest = deriveDigest(secretKey, domain + ":" + worldKey + ":" + cellX + ":" + cellZ);
        ByteBuffer buf = ByteBuffer.wrap(digest);
        long r1 = buf.getLong();
        long r2 = buf.getLong();
        long r3 = buf.getLong();
        int ox = Math.floorMod(r1, cellSize);
        int oz = Math.floorMod(r2, cellSize);
        int oy = minY + Math.floorMod(r3, Math.max(1, yRange));
        long x = cellX * (long) cellSize + ox;
        long z = cellZ * (long) cellSize + oz;
        return new int[]{clampWorldCoord(x), oy, clampWorldCoord(z)};
    }

    private int[] deriveCellPoint2D(String domain, String worldKey, long cellX, long cellZ, int cellSize) {
        byte[] digest = deriveDigest(secretKey, domain + ":" + worldKey + ":" + cellX + ":" + cellZ);
        ByteBuffer buf = ByteBuffer.wrap(digest);
        long r1 = buf.getLong();
        long r2 = buf.getLong();
        int ox = Math.floorMod(r1, cellSize);
        int oz = Math.floorMod(r2, cellSize);
        long x = cellX * (long) cellSize + ox;
        long z = cellZ * (long) cellSize + oz;
        return new int[]{clampWorldCoord(x), clampWorldCoord(z)};
    }

    private static int clampWorldCoord(long v) {
        // Fold out-of-bounds macro-cell coordinates inward instead of clamping to exact +-29,999,984 (0 mod 16).
        final long limit = 29_999_983L;
        if (v > limit) {
            long over = (v - limit) % (2 * limit);
            return (int) (limit - over);
        }
        if (v < -limit) {
            long over = (-limit - v) % (2 * limit);
            return (int) (-limit + over);
        }
        return (int) v;
    }

    public int[] assignFakeStronghold(Player player, int minDist, int maxDist) {
        Location loc = player.getLocation();
        int[] xyz = deriveDeterministicFakeStronghold(
                player.getWorld().getUID(),
                loc.getBlockX(), loc.getBlockZ(),
                player.getWorld().getMinHeight(),
                player.getWorld().getMaxHeight(),
                minDist, maxDist
        );
        fakeStrongholds.put(player.getUniqueId(), new long[]{xyz[0], xyz[1], xyz[2]});
        return new int[]{xyz[0], xyz[2]};
    }

    public int[] assignFakeStrongholdAround(UUID uuid, int originX, int originZ,
                                            int worldMinY, int worldMaxY,
                                            int minDist, int maxDist) {
        ThreadLocalRandom tlr = ThreadLocalRandom.current();
        double angle = tlr.nextDouble() * 2.0 * Math.PI;
        int dist = minDist + tlr.nextInt(Math.max(1, maxDist - minDist + 1));
        int x = originX + (int) Math.round(Math.cos(angle) * dist);
        int z = originZ + (int) Math.round(Math.sin(angle) * dist);

        int worldSpan = Math.max(1, worldMaxY - worldMinY);
        int minY = worldSpan <= 16 ? worldMinY : worldMinY + 8;
        int upperBound = worldSpan <= 16 ? worldMaxY : worldMaxY - 8;
        int maxY = Math.max(minY + 1, Math.min(upperBound, minY + 72));
        int y = minY + tlr.nextInt(Math.max(1, maxY - minY));

        if (uuid != null) {
            fakeStrongholds.put(uuid, new long[]{x, y, z});
        }
        return new int[]{x, z};
    }

    public int[] getFakeStronghold(UUID uuid) {
        if (uuid == null) return null;
        long[] packed = fakeStrongholds.get(uuid);
        return packed == null ? null : new int[]{(int) packed[0], (int) packed[2]};
    }

    public int getFakeStrongholdY(UUID uuid, int fallback) {
        if (uuid == null) return fallback;
        long[] packed = fakeStrongholds.get(uuid);
        return packed != null ? (int) packed[1] : fallback;
    }

    public boolean hasFakeStronghold(UUID uuid) {
        return uuid != null && fakeStrongholds.containsKey(uuid);
    }

    public int[] getOrAssignFakeStructureLocation(Player player, String structureKey,
                                                  int minOffset, int maxOffset) {
        Location loc = player.getLocation();
        return deriveDeterministicFakeStructure(
                player.getWorld().getUID(),
                structureKey,
                loc.getBlockX(),
                loc.getBlockZ(),
                minOffset,
                maxOffset
        );
    }

    public int trackedCount() {
        return playerSeeds.size();
    }

    private long nextMixedLong() {
        long z = ThreadLocalRandom.current().nextLong() ^ sessionSalt;
        z = (z ^ (z >>> 30)) * 0xbf58476d1ce4e5b9L;
        z = (z ^ (z >>> 27)) * 0x94d049bb133111ebL;
        return z ^ (z >>> 31);
    }
}
