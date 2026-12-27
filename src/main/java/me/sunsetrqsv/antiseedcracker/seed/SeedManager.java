package me.sunsetrqsv.antiseedcracker.seed;

import org.bukkit.entity.Player;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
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
import java.util.Iterator;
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
 * </ul>
 * Hot Netty and region paths use lock-free map lookups and SplitMix64 / {@link ThreadLocalRandom}.
 */
public final class SeedManager {

    private static final int    MAX_CACHED_STRUCTURES_PER_PLAYER = 64;
    private static final int    MAX_CACHED_WORLD_GROUPS          = 256;
    private static final int    SECRET_KEY_BYTES                 = 32;
    private static final String SECRET_KEY_FILENAME              = "secret.key";
    private static final String HMAC_ALGORITHM                   = "HmacSHA256";

    private final ConcurrentHashMap<UUID, Long> playerSeeds = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, long[]> fakeStrongholds = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, ConcurrentHashMap<String, int[]>> fakeStructureLocations =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Long> groupStealthSeeds = new ConcurrentHashMap<>();

    private final byte[] secretKey;
    private final long sessionSalt;
    private final long stealthHashedSeed;

    public SeedManager() {
        this.secretKey = generateSecretBytes();
        this.sessionSalt = deriveLong(secretKey, "session-salt");
        this.stealthHashedSeed = deriveLong(secretKey, "stealth-hashed-seed");
    }

    public SeedManager(File dataFolder, Logger logger) {
        this.secretKey = loadOrCreateSecretKey(dataFolder, logger);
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
            }
            Files.createDirectories(dataFolder.toPath());
            byte[] fresh = generateSecretBytes();
            Files.write(keyPath, fresh);
            restrictPermissions(keyPath);
            return fresh;
        } catch (IOException e) {
            if (logger != null) {
                logger.warning("[AntiSeedCracker] Could not persist " + SECRET_KEY_FILENAME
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

    private static long deriveLong(byte[] key, String label) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(key, HMAC_ALGORITHM));
            byte[] digest = mac.doFinal(label.getBytes(StandardCharsets.UTF_8));
            return ByteBuffer.wrap(digest, 0, Long.BYTES).getLong();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 unavailable on JVM", e);
        }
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

    public long getSessionSalt() {
        return sessionSalt;
    }

    public void removePlayer(UUID uuid) {
        if (uuid == null) return;
        playerSeeds.remove(uuid);
        fakeStrongholds.remove(uuid);
        fakeStructureLocations.remove(uuid);
    }

    /**
     * Sweeps any stale per-player entries that raced between an outbound Netty packet and
     * {@code PlayerQuitEvent}, preventing unbounded map growth over long server uptimes.
     */
    public void pruneOfflinePlayers(Set<UUID> onlineUuids) {
        if (onlineUuids == null) return;
        playerSeeds.keySet().removeIf(uid -> !onlineUuids.contains(uid));
        fakeStrongholds.keySet().removeIf(uid -> !onlineUuids.contains(uid));
        fakeStructureLocations.keySet().removeIf(uid -> !onlineUuids.contains(uid));
    }

    public int[] assignFakeStronghold(Player player, int minDist, int maxDist) {
        return assignFakeStrongholdAround(
                player.getUniqueId(),
                0, 0,
                player.getWorld().getMinHeight(),
                player.getWorld().getMaxHeight(),
                minDist, maxDist
        );
    }

    public int[] assignFakeStrongholdAround(UUID uuid, int originX, int originZ,
                                            int worldMinY, int worldMaxY,
                                            int minDist, int maxDist) {
        ThreadLocalRandom tlr = ThreadLocalRandom.current();
        double angle = tlr.nextDouble() * 2.0 * Math.PI;
        int dist = minDist + tlr.nextInt(Math.max(1, maxDist - minDist + 1));
        int x = originX + (int) Math.round(Math.cos(angle) * dist);
        int z = originZ + (int) Math.round(Math.sin(angle) * dist);

        int minY = worldMinY + 8;
        int maxY = Math.max(minY + 1, Math.min(worldMaxY - 8, minY + 72));
        int y = minY + tlr.nextInt(maxY - minY);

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
        String scopedKey = player.getWorld().getUID() + ":" + structureKey;
        ConcurrentHashMap<String, int[]> perPlayer = fakeStructureLocations
                .computeIfAbsent(player.getUniqueId(), k -> new ConcurrentHashMap<>());
        if (perPlayer.size() >= MAX_CACHED_STRUCTURES_PER_PLAYER && !perPlayer.containsKey(scopedKey)) {
            int toEvict = MAX_CACHED_STRUCTURES_PER_PLAYER / 4;
            Iterator<String> it = perPlayer.keySet().iterator();
            while (toEvict-- > 0 && it.hasNext()) {
                it.next();
                it.remove();
            }
        }
        return perPlayer.computeIfAbsent(scopedKey, k -> {
            ThreadLocalRandom tlr = ThreadLocalRandom.current();
            double angle = tlr.nextDouble() * 2.0 * Math.PI;
            int dist = minOffset + tlr.nextInt(Math.max(1, maxOffset - minOffset + 1));
            int baseX = (int) player.getLocation().getX();
            int baseZ = (int) player.getLocation().getZ();
            int x = ((baseX + (int) Math.round(Math.cos(angle) * dist)) >> 4) << 4;
            int z = ((baseZ + (int) Math.round(Math.sin(angle) * dist)) >> 4) << 4;
            return new int[]{x, z};
        });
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
