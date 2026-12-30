package me.sunsetrqsv.antiseedcracker.packets;

import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.event.UserDisconnectEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.sound.Sound;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.util.Vector3i;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEffect;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSoundEffect;
import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;
import me.sunsetrqsv.antiseedcracker.database.DatabaseManager;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.LongAdder;

/**
 * Zero-friction coordinate-exploit shield on the outbound Netty pipeline.
 *
 * <p>Neutralizes two classic client-mod coordinate triangulation vectors (Meteor {@code SoundLocator},
 * RusherHack / Wurst {@code Coord Logger}) without altering audibility or Survival gameplay:
 * <ul>
 *   <li><b>Global level events ({@code ClientboundLevelEventPacket} / {@code EFFECT})</b>:
 *       Wither spawn ({@code 1023}), Ender Dragon death ({@code 1028}), and End Portal activation
 *       ({@code 1038}) broadcast exact world-space {@code BlockPos (x, y, z)} to every player when
 *       {@code global_sound_events} is enabled. Rewrites the packet position to the receiving
 *       player's cached coordinates so the sound plays identically with zero coordinate leak.</li>
 *   <li><b>Distant thunder ({@code ClientboundSoundPacket} / {@code SOUND_EFFECT})</b>:
 *       Lightning thunder ({@code entity.lightning_bolt.thunder}) is audible up to 160,000 blocks
 *       away, leaking loaded-chunk base locations. When the sound origin is farther than the
 *       configured horizontal threshold (default {@code 128} blocks), rewrites the origin to the
 *       receiving player's cached position (block-space {@link Vector3d}; PacketEvents scales by
 *       {@code 8.0F} on write) AND randomizes the packet {@code seed} and {@code pitch} within the
 *       vanilla {@code [0.8, 1.0]} range to defeat cross-account strike fingerprinting.</li>
 * </ul>
 *
 * <p>Uses a thread-safe cached coordinate table updated from Bukkit/Folia entity events so the Netty
 * thread never calls {@code player.getLocation()} cross-region.
 */
public final class GlobalSoundCoordInterceptor extends PacketListenerAbstract {

    public static final int EFFECT_WITHER_SPAWN       = 1023;
    public static final int EFFECT_ENDER_DRAGON_DEATH = 1028;
    public static final int EFFECT_END_PORTAL_OPEN    = 1038;

    private static final int   MAX_WORLD_BORDER_COORD = 30_000_000;
    private static final long  DEFAULT_FALLBACK_PACKED = packPos(0, 64, 0);

    private final AntiSeedCrackerPlugin plugin;
    private final Map<UUID, Long> cachedPlayerPos = new ConcurrentHashMap<>();
    private final Map<Integer, Long> lastEffectLogSecond = new ConcurrentHashMap<>();
    private final LongAdder spoofedPacketCount = new LongAdder();

    public GlobalSoundCoordInterceptor(AntiSeedCrackerPlugin plugin) {
        super(PacketListenerPriority.HIGHEST);
        this.plugin = plugin;
    }

    public void updatePlayerPosition(UUID uuid, int blockX, int blockY, int blockZ) {
        if (uuid != null) {
            cachedPlayerPos.put(uuid, packPos(
                    clampCoord(blockX),
                    Math.max(-2048, Math.min(2047, blockY)),
                    clampCoord(blockZ)));
        }
    }

    static long packPos(int x, int y, int z) {
        return (((long) x & 0x3FFFFFFL) << 38)
             | (((long) z & 0x3FFFFFFL) << 12)
             | ((long) y & 0xFFFL);
    }

    static int unpackX(long packed) { return (int) (packed >> 38); }
    static int unpackZ(long packed) { return (int) ((packed << 26) >> 38); }
    static int unpackY(long packed) { return (int) ((packed << 52) >> 52); }

    public static int clampCoord(int coord) {
        return Math.max(-MAX_WORLD_BORDER_COORD, Math.min(MAX_WORLD_BORDER_COORD, coord));
    }

    public void removePlayer(UUID uuid) {
        if (uuid != null) {
            cachedPlayerPos.remove(uuid);
        }
    }

    public void clearAll() {
        cachedPlayerPos.clear();
    }

    public long getSpoofedPacketCount() {
        return spoofedPacketCount.sum();
    }

    @Override
    public void onUserDisconnect(UserDisconnectEvent event) {
        User user = event.getUser();
        if (user != null && user.getUUID() != null) {
            cachedPlayerPos.remove(user.getUUID());
        }
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        if (event.isCancelled()) return;
        var packetType = event.getPacketType();
        if (packetType == PacketType.Play.Server.EFFECT) {
            handleEffect(event);
        } else if (packetType == PacketType.Play.Server.SOUND_EFFECT) {
            handleSoundEffect(event);
        }
    }

    private void handleEffect(PacketSendEvent event) {
        var cfg = plugin.getPluginConfig();
        if (!cfg.isSpoofGlobalSounds()) return;

        try {
            WrapperPlayServerEffect wrapper = new WrapperPlayServerEffect(event);
            if (!isGlobalCoordEffect(wrapper.getType())) {
                event.setLastUsedWrapper(null);
                return;
            }

            User user = event.getUser();
            UUID uuid = user != null ? user.getUUID() : null;
            long packed = resolveCachedPos(uuid);
            int px = unpackX(packed), py = unpackY(packed), pz = unpackZ(packed);
            Vector3i origin = wrapper.getPosition();
            int maxDist = cfg.getThunderMaxUnspoofedDistance();
            if (!wrapper.isGlobalEvent() && origin != null
                    && !exceedsHorizontalDistance(origin.getX(), origin.getZ(), px, pz, maxDist)) {
                event.setLastUsedWrapper(null);
                return;
            }

            wrapper.setPosition(new Vector3i(px, py, pz));
            event.markForReEncode(true);
            spoofedPacketCount.increment();

            DatabaseManager db = plugin.getDatabaseManager();
            if (db != null && cfg.isDatabaseLogEvents()) {
                long epochSec = System.currentTimeMillis() / 1000L;
                Long prevSec = lastEffectLogSecond.put(wrapper.getType(), epochSec);
                if (prevSec == null || prevSec != epochSec) {
                    logSpoofedEvent(db, user, "EFFECT " + wrapper.getType() + " origin masked");
                }
            }
        } catch (Exception e) {
            event.setLastUsedWrapper(null);
            event.markForReEncode(false);
            plugin.getLogger().fine("[ASC] GlobalSoundCoordInterceptor EFFECT skipped: " + e.getMessage());
        }
    }

    private void handleSoundEffect(PacketSendEvent event) {
        var cfg = plugin.getPluginConfig();
        if (!cfg.isSpoofDistantThunder()) return;

        try {
            WrapperPlayServerSoundEffect wrapper = new WrapperPlayServerSoundEffect(event);
            Sound sound = wrapper.getSound();
            if (!isThunderSound(sound)) {
                event.setLastUsedWrapper(null);
                return;
            }

            User user = event.getUser();
            UUID uuid = user != null ? user.getUUID() : null;
            long packed = resolveCachedPos(uuid);
            int px = unpackX(packed), py = unpackY(packed), pz = unpackZ(packed);
            Vector3d origin = wrapper.getPosition();
            int maxDist = cfg.getThunderMaxUnspoofedDistance();
            if (origin != null && !exceedsHorizontalDistance(origin.getX(), origin.getZ(), px, pz, maxDist)) {
                event.setLastUsedWrapper(null);
                return;
            }

            // PacketEvents WrapperPlayServerSoundEffect uses block-space Vector3d and multiplies by 8.0F on write.
            wrapper.setPosition(new Vector3d(px, py, pz));
            ThreadLocalRandom rng = ThreadLocalRandom.current();
            wrapper.setSeed(rng.nextLong());
            // Randomize pitch within vanilla thunder range [0.8, 1.0] only for lightning/trident thunder (not raid horns).
            if (sound != null && sound.getSoundId() != null
                    && isLightningPitchSoundKey(sound.getSoundId().getKey())) {
                wrapper.setPitch(0.8f + rng.nextFloat() * 0.2f);
            }
            event.markForReEncode(true);
            spoofedPacketCount.increment();
        } catch (Exception e) {
            event.setLastUsedWrapper(null);
            event.markForReEncode(false);
            plugin.getLogger().fine("[ASC] GlobalSoundCoordInterceptor SOUND_EFFECT skipped: " + e.getMessage());
        }
    }

    private long resolveCachedPos(UUID uuid) {
        if (uuid != null) {
            Long pos = cachedPlayerPos.get(uuid);
            if (pos != null) return pos;
        }
        return DEFAULT_FALLBACK_PACKED;
    }

    private static void logSpoofedEvent(DatabaseManager db, User user, String detail) {
        UUID uuid = user != null ? user.getUUID() : null;
        String name = user != null && user.getName() != null ? user.getName() : "unknown";
        db.logEvent(DatabaseManager.EventType.GLOBAL_SOUND_COORD_SPOOFED,
                uuid != null ? uuid.toString() : "", name, "global", detail);
    }

    public static boolean isGlobalCoordEffect(int effectType) {
        return effectType == EFFECT_WITHER_SPAWN
                || effectType == EFFECT_ENDER_DRAGON_DEATH
                || effectType == EFFECT_END_PORTAL_OPEN;
    }

    static boolean isThunderSound(Sound sound) {
        if (sound == null || sound.getSoundId() == null) return false;
        return isThunderSoundKey(sound.getSoundId().getKey());
    }

    public static boolean isThunderSoundKey(String key) {
        if (key == null) return false;
        int start = key.indexOf(':') + 1;
        int len = key.length() - start;
        return matchesIgnoreCase(key, start, len, "entity.lightning_bolt.thunder")
                || matchesIgnoreCase(key, start, len, "entity.lightning.thunder")
                || matchesIgnoreCase(key, start, len, "item.trident.thunder")
                || matchesIgnoreCase(key, start, len, "event.raid.horn");
    }

    public static boolean isLightningPitchSoundKey(String key) {
        if (key == null) return false;
        int start = key.indexOf(':') + 1;
        int len = key.length() - start;
        return matchesIgnoreCase(key, start, len, "entity.lightning_bolt.thunder")
                || matchesIgnoreCase(key, start, len, "entity.lightning.thunder")
                || matchesIgnoreCase(key, start, len, "item.trident.thunder");
    }

    private static boolean matchesIgnoreCase(String s, int offset, int len, String target) {
        return len == target.length() && s.regionMatches(true, offset, target, 0, len);
    }

    public static boolean exceedsHorizontalDistance(double x1, double z1, double x2, double z2, int maxDist) {
        double dx = x1 - x2;
        double dz = z1 - z2;
        double limit = Math.max(0, maxDist);
        return (dx * dx + dz * dz) > (limit * limit);
    }

    public static boolean shouldSpoofDistantThunder(String soundKey, double originX, double originZ,
                                                    double playerX, double playerZ, int maxDist) {
        return isThunderSoundKey(soundKey)
                && exceedsHorizontalDistance(originX, originZ, playerX, playerZ, maxDist);
    }
}
