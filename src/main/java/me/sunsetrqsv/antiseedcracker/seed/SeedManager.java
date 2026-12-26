package me.sunsetrqsv.antiseedcracker.seed;

import org.bukkit.entity.Player;

import java.security.SecureRandom;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Lock-free session seed state. Uses {@link SecureRandom} once at boot for 128-bit secret
 * material and pure SplitMix64 / {@link ThreadLocalRandom} on hot Netty and region paths.
 */
public final class SeedManager {

    private static final int MAX_CACHED_STRUCTURES_PER_PLAYER = 64;

    private final ConcurrentHashMap<UUID, Long> playerSeeds = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, long[]> fakeStrongholds = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, ConcurrentHashMap<String, int[]>> fakeStructureLocations =
            new ConcurrentHashMap<>();

    private final long sessionSalt;
    private final long stealthHashedSeed;

    public SeedManager() {
        SecureRandom bootRng = new SecureRandom();
        this.sessionSalt = bootRng.nextLong();
        this.stealthHashedSeed = bootRng.nextLong();
    }

    public long assignSeed(UUID uuid) {
        long seed = nextMixedLong();
        if (uuid != null) {
            playerSeeds.put(uuid, seed);
        }
        return seed;
    }

    /**
     * Returns a stable per-boot fake hashed seed in stealth mode (so reconnecting or respawning
     * does not betray packet spoofing), or a per-player seed when rotation is enabled.
     */
    public long getOrCreateFakeSeed(UUID uuid, boolean stealthStable) {
        if (stealthStable) {
            return stealthHashedSeed;
        }
        if (uuid == null) {
            return nextMixedLong();
        }
        return playerSeeds.computeIfAbsent(uuid, k -> nextMixedLong());
    }

    public long getOrCreateFakeSeed(UUID uuid) {
        return getOrCreateFakeSeed(uuid, false);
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
        ConcurrentHashMap<String, int[]> perPlayer = fakeStructureLocations
                .computeIfAbsent(player.getUniqueId(), k -> new ConcurrentHashMap<>());
        if (perPlayer.size() >= MAX_CACHED_STRUCTURES_PER_PLAYER && !perPlayer.containsKey(structureKey)) {
            perPlayer.clear();
        }
        return perPlayer.computeIfAbsent(structureKey, k -> {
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
