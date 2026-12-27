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
 *       receiving player's cached position so ambient thunder stays natural while triangulation fails.</li>
 * </ul>
 *
 * <p>Uses a thread-safe cached coordinate table updated from Bukkit/Folia entity events so the Netty
 * thread never calls {@code player.getLocation()} cross-region.
 */
public final class GlobalSoundCoordInterceptor extends PacketListenerAbstract {

    public static final int EFFECT_WITHER_SPAWN       = 1023;
    public static final int EFFECT_ENDER_DRAGON_DEATH = 1028;
    public static final int EFFECT_END_PORTAL_OPEN    = 1038;

    private static final int[] DEFAULT_FALLBACK_POS = new int[]{0, 64, 0};

    private final AntiSeedCrackerPlugin plugin;
    private final Map<UUID, int[]> cachedPlayerPos = new ConcurrentHashMap<>();

    public GlobalSoundCoordInterceptor(AntiSeedCrackerPlugin plugin) {
        super(PacketListenerPriority.HIGHEST);
        this.plugin = plugin;
    }

    public void updatePlayerPosition(UUID uuid, int blockX, int blockY, int blockZ) {
        if (uuid != null) {
            cachedPlayerPos.put(uuid, new int[]{blockX, blockY, blockZ});
        }
    }

    public void removePlayer(UUID uuid) {
        if (uuid != null) {
            cachedPlayerPos.remove(uuid);
        }
    }

    public void clearAll() {
        cachedPlayerPos.clear();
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
            if (!wrapper.isGlobalEvent() || !isGlobalCoordEffect(wrapper.getType())) return;

            User user = event.getUser();
            UUID uuid = user != null ? user.getUUID() : null;
            int[] pos = resolveCachedPos(uuid);
            wrapper.setPosition(new Vector3i(pos[0], pos[1], pos[2]));
            event.markForReEncode(true);

            logSpoofedEvent(user, "EFFECT " + wrapper.getType() + " origin masked");
        } catch (Exception e) {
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
            if (!isThunderSound(sound)) return;

            User user = event.getUser();
            UUID uuid = user != null ? user.getUUID() : null;
            int[] pos = resolveCachedPos(uuid);
            Vector3d origin = wrapper.getPosition();
            int maxDist = cfg.getThunderMaxUnspoofedDistance();
            if (origin != null && !exceedsHorizontalDistance(origin.getX(), origin.getZ(), pos[0], pos[2], maxDist)) {
                return;
            }

            wrapper.setPosition(new Vector3d(pos[0], pos[1], pos[2]));
            event.markForReEncode(true);
        } catch (Exception e) {
            event.markForReEncode(false);
            plugin.getLogger().fine("[ASC] GlobalSoundCoordInterceptor SOUND_EFFECT skipped: " + e.getMessage());
        }
    }

    private int[] resolveCachedPos(UUID uuid) {
        if (uuid != null) {
            int[] pos = cachedPlayerPos.get(uuid);
            if (pos != null) return pos;
        }
        return DEFAULT_FALLBACK_POS;
    }

    private void logSpoofedEvent(User user, String detail) {
        var cfg = plugin.getPluginConfig();
        DatabaseManager db = plugin.getDatabaseManager();
        if (db != null && cfg.isDatabaseLogEvents()) {
            UUID uuid = user != null ? user.getUUID() : null;
            String name = user != null && user.getName() != null ? user.getName() : "unknown";
            db.logEvent(DatabaseManager.EventType.GLOBAL_SOUND_COORD_SPOOFED,
                    uuid != null ? uuid.toString() : "", name, "global", detail);
        }
    }

    static boolean isGlobalCoordEffect(int effectType) {
        return effectType == EFFECT_WITHER_SPAWN
                || effectType == EFFECT_ENDER_DRAGON_DEATH
                || effectType == EFFECT_END_PORTAL_OPEN;
    }

    static boolean isThunderSound(Sound sound) {
        if (sound == null || sound.getSoundId() == null) return false;
        return isThunderSoundKey(sound.getSoundId().getKey());
    }

    static boolean isThunderSoundKey(String key) {
        if (key == null) return false;
        String lower = key.toLowerCase(Locale.ROOT);
        int colon = lower.indexOf(':');
        if (colon >= 0) lower = lower.substring(colon + 1);
        return lower.equals("entity.lightning_bolt.thunder")
                || lower.equals("entity.lightning.thunder")
                || lower.equals("item.trident.thunder");
    }

    static boolean exceedsHorizontalDistance(double x1, double z1, double x2, double z2, int maxDist) {
        double dx = x1 - x2;
        double dz = z1 - z2;
        double limit = Math.max(0, maxDist);
        return (dx * dx + dz * dz) > (limit * limit);
    }
}
