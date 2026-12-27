package me.sunsetrqsv.antiseedcracker.packets;

import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerJoinGame;
import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;
import me.sunsetrqsv.antiseedcracker.database.DatabaseManager;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Intercepts {@code JOIN_GAME} on MC 26.1-26.3 and replaces {@code hashedSeed} with a
 * restart-stable dimension-group HMAC seed. Reads the destination world name directly from
 * {@link WrapperPlayServerJoinGame#getWorldName()} so the Netty thread never touches Bukkit
 * entity/world state (Folia-safe).
 */
public final class LoginPacketInterceptor extends PacketListenerAbstract {

    private final AntiSeedCrackerPlugin plugin;
    private final AtomicBoolean warnedOnce = new AtomicBoolean(false);

    public LoginPacketInterceptor(AntiSeedCrackerPlugin plugin) {
        super(PacketListenerPriority.HIGHEST);
        this.plugin = plugin;
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        if (event.isCancelled()) return;
        if (event.getPacketType() != PacketType.Play.Server.JOIN_GAME) return;
        var cfg = plugin.getPluginConfig();
        if (!cfg.isInterceptLogin()) return;
        if (event.getServerVersion().isNewerThanOrEquals(ServerVersion.V_26_4)) return;

        User user = event.getUser();
        UUID uuid = user != null ? user.getUUID() : null;
        String name = user != null && user.getName() != null ? user.getName() : "unknown";

        try {
            WrapperPlayServerJoinGame wrapper = new WrapperPlayServerJoinGame(event);
            String worldName = wrapper.getWorldName();

            boolean stealthStable = cfg.isStealthMode() && !cfg.isRotateOnRespawn();
            long fakeSeed = plugin.getSeedManager().getOrCreateFakeSeed(uuid, stealthStable, worldName);

            wrapper.setHashedSeed(fakeSeed);
            event.markForReEncode(true);

            DatabaseManager db = plugin.getDatabaseManager();
            if (db != null && cfg.isDatabaseLogEvents()) {
                db.logEvent(DatabaseManager.EventType.SEED_PACKET_SPOOFED,
                        uuid != null ? uuid.toString() : "", name,
                        worldName != null ? worldName : "login",
                        "JOIN_GAME hashedSeed spoofed");
            }
        } catch (Exception e) {
            event.setLastUsedWrapper(null);
            event.markForReEncode(false);
            if (warnedOnce.compareAndSet(false, true)) {
                plugin.getLogger().warning("[AntiSeedCracker] Failed to spoof login seed for " + name
                        + " (further occurrences logged at FINE): " + e.getMessage());
            } else {
                plugin.getLogger().fine("[AntiSeedCracker] Failed to spoof login seed for " + name + ": " + e.getMessage());
            }
        }
    }
}
