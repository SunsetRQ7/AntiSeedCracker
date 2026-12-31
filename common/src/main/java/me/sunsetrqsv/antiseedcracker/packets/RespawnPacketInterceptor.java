package me.sunsetrqsv.antiseedcracker.packets;

import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerRespawn;
import me.sunsetrqsv.antiseedcracker.common.AntiSeedCrackerRuntime;
import me.sunsetrqsv.antiseedcracker.database.DatabaseManager;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Intercepts {@code RESPAWN} on MC 1.21.0-26.3 and replaces {@code hashedSeed} with a
 * restart-stable dimension-group HMAC seed (or rotated seed if configured). Automatically
 * skips on MC 26.4+ where Mojang removed {@code hashedSeed} from the respawn packet.
 */
public final class RespawnPacketInterceptor extends PacketListenerAbstract {

    private final AntiSeedCrackerRuntime runtime;
    private final AtomicBoolean warnedOnce = new AtomicBoolean(false);

    public RespawnPacketInterceptor(AntiSeedCrackerRuntime runtime) {
        super(PacketListenerPriority.HIGHEST);
        this.runtime = runtime;
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        if (event.isCancelled()) return;
        if (event.getPacketType() != PacketType.Play.Server.RESPAWN) return;
        var cfg = runtime.getCoreConfig();
        if (!cfg.isInterceptRespawn()) return;
        if (event.getServerVersion().isNewerThanOrEquals(ServerVersion.V_26_4)) return;

        User user = event.getUser();
        UUID uuid = user != null ? user.getUUID() : null;
        String name = user != null && user.getName() != null ? user.getName() : "unknown";

        try {
            WrapperPlayServerRespawn wrapper = new WrapperPlayServerRespawn(event);
            String worldName = wrapper.getWorldName().orElse(null);

            long fakeSeed;
            if (cfg.isRotateOnRespawn()) {
                fakeSeed = uuid != null
                        ? runtime.getSeedManager().rotateSeed(uuid)
                        : runtime.getSeedManager().generateEphemeralSeed();
            } else {
                fakeSeed = runtime.getSeedManager().getOrCreateFakeSeed(uuid, cfg.isStealthMode(), worldName);
            }

            wrapper.setHashedSeed(fakeSeed);
            event.markForReEncode(true);

            DatabaseManager db = runtime.getDatabaseManager();
            if (db != null && cfg.isDatabaseLogEvents()) {
                db.logEvent(DatabaseManager.EventType.SEED_PACKET_SPOOFED,
                        uuid != null ? uuid.toString() : "", name,
                        worldName != null ? worldName : "respawn",
                        "RESPAWN hashedSeed spoofed");
            }
        } catch (Exception e) {
            event.setLastUsedWrapper(null);
            event.markForReEncode(false);
            if (warnedOnce.compareAndSet(false, true)) {
                runtime.getLogger().warning("Failed to spoof respawn seed for " + name
                        + " (further occurrences logged at FINE): " + e.getMessage());
            } else {
                runtime.getLogger().fine("Failed to spoof respawn seed for " + name + ": " + e.getMessage());
            }
        }
    }
}
