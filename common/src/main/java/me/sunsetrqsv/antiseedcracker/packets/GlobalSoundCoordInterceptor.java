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
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntitySoundEffect;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSoundEffect;
import me.sunsetrqsv.antiseedcracker.common.AntiSeedCrackerRuntime;
import me.sunsetrqsv.antiseedcracker.database.DatabaseManager;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.LongAdder;

/**
 * Zero-friction coordinate-exploit shield on the outbound Netty pipeline covering
 * {@code EFFECT} (1023/1028/1038), {@code SOUND_EFFECT} (thunder/trident/raid horn),
 * and {@code ENTITY_SOUND_EFFECT} (entity-bound thunder/trident/raid horn).
 */
public final class GlobalSoundCoordInterceptor extends PacketListenerAbstract {

    public static final int EFFECT_WITHER_SPAWN       = 1023;
    public static final int EFFECT_ENDER_DRAGON_DEATH = 1028;
    public static final int EFFECT_END_PORTAL_OPEN    = 1038;

    private static final int  MAX_WORLD_BORDER_COORD = 30_000_000;
    private static final long DEFAULT_FALLBACK_PACKED = packPos(0, 64, 0);

    private final AntiSeedCrackerRuntime runtime;
    private final Map<UUID, Long> cachedPlayerPos = new ConcurrentHashMap<>();
    private final Map<Integer, Long> lastEffectLogSecond = new ConcurrentHashMap<>();
    private final LongAdder spoofedPacketCount = new LongAdder();

    public GlobalSoundCoordInterceptor(AntiSeedCrackerRuntime runtime) {
        super(PacketListenerPriority.HIGHEST);
        this.runtime = runtime;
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
        lastEffectLogSecond.clear();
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
        } else if (packetType == PacketType.Play.Server.ENTITY_SOUND_EFFECT) {
            handleEntitySoundEffect(event);
        }
    }

    private void handleEffect(PacketSendEvent event) {
        var cfg = runtime.getCoreConfig();
        if (!cfg.isSpoofGlobalSounds()) return;

        try {
            WrapperPlayServerEffect wrapper = new WrapperPlayServerEffect(event);
            if (!isGlobalCoordEffect(wrapper.getType())) {
                event.setLastUsedWrapper(null);
                return;
            }

            User user = event.getUser();
            UUID uuid = user != null ? user.getUUID() : null;
            Long cached = uuid != null ? cachedPlayerPos.get(uuid) : null;
            long packed = cached != null ? cached : DEFAULT_FALLBACK_PACKED;
            int px = unpackX(packed), py = unpackY(packed), pz = unpackZ(packed);
            Vector3i origin = wrapper.getPosition();
            int maxDist = cfg.getThunderMaxUnspoofedDistance();
            if (!wrapper.isGlobalEvent() && cached != null && origin != null
                    && !exceedsHorizontalDistance(origin.getX(), origin.getZ(), px, pz, maxDist)) {
                event.setLastUsedWrapper(null);
                return;
            }

            wrapper.setPosition(new Vector3i(px, py, pz));
            event.markForReEncode(true);
            spoofedPacketCount.increment();

            DatabaseManager db = runtime.getDatabaseManager();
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
            runtime.getLogger().fine("[ASC] GlobalSoundCoordInterceptor EFFECT skipped: " + e.getMessage());
        }
    }

    private void handleSoundEffect(PacketSendEvent event) {
        var cfg = runtime.getCoreConfig();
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
            Long cached = uuid != null ? cachedPlayerPos.get(uuid) : null;
            long packed = cached != null ? cached : DEFAULT_FALLBACK_PACKED;
            int px = unpackX(packed), py = unpackY(packed), pz = unpackZ(packed);
            Vector3d origin = wrapper.getPosition();
            int maxDist = cfg.getThunderMaxUnspoofedDistance();
            if (cached != null && origin != null
                    && !exceedsHorizontalDistance(origin.getX(), origin.getZ(), px, pz, maxDist)) {
                event.setLastUsedWrapper(null);
                return;
            }

            wrapper.setPosition(new Vector3d(px, py, pz));
            ThreadLocalRandom rng = ThreadLocalRandom.current();
            wrapper.setSeed(rng.nextLong());
            if (sound != null && sound.getSoundId() != null
                    && isLightningPitchSoundKey(sound.getSoundId().getKey())) {
                wrapper.setPitch(0.8f + rng.nextFloat() * 0.2f);
            }
            event.markForReEncode(true);
            spoofedPacketCount.increment();
        } catch (Exception e) {
            event.setLastUsedWrapper(null);
            event.markForReEncode(false);
            runtime.getLogger().fine("[ASC] GlobalSoundCoordInterceptor SOUND_EFFECT skipped: " + e.getMessage());
        }
    }

    private void handleEntitySoundEffect(PacketSendEvent event) {
        var cfg = runtime.getCoreConfig();
        if (!cfg.isSpoofDistantThunder()) return;

        try {
            WrapperPlayServerEntitySoundEffect wrapper = new WrapperPlayServerEntitySoundEffect(event);
            Sound sound = wrapper.getSound();
            if (!isThunderSound(sound)) {
                event.setLastUsedWrapper(null);
                return;
            }
            ThreadLocalRandom rng = ThreadLocalRandom.current();
            wrapper.setSeed(rng.nextLong());
            if (sound != null && sound.getSoundId() != null
                    && isLightningPitchSoundKey(sound.getSoundId().getKey())) {
                wrapper.setPitch(0.8f + rng.nextFloat() * 0.2f);
            }
            event.markForReEncode(true);
            spoofedPacketCount.increment();
        } catch (Exception e) {
            event.setLastUsedWrapper(null);
            event.markForReEncode(false);
            runtime.getLogger().fine("[ASC] GlobalSoundCoordInterceptor ENTITY_SOUND_EFFECT skipped: " + e.getMessage());
        }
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

    public static boolean exceedsHorizontalDistance(double x1, double z1, double x2, double z2, int threshold) {
        double dx = x1 - x2;
        double dz = z1 - z2;
        double t = Math.max(0, threshold);
        return (dx * dx + dz * dz) > (t * t);
    }

    public static boolean shouldSpoofDistantThunder(String soundKey, double originX, double originZ,
                                                    double playerX, double playerZ, int maxDist) {
        return isThunderSoundKey(soundKey)
                && exceedsHorizontalDistance(originX, originZ, playerX, playerZ, maxDist);
    }
}
