package me.sunsetrqsv.antiseedcracker.packets;

import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerRespawn;
import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;
import me.sunsetrqsv.antiseedcracker.database.DatabaseManager;

import java.util.UUID;

public final class RespawnPacketInterceptor extends PacketListenerAbstract {

    private final AntiSeedCrackerPlugin plugin;

    public RespawnPacketInterceptor(AntiSeedCrackerPlugin plugin) {
        super(PacketListenerPriority.HIGHEST);
        this.plugin = plugin;
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        if (event.isCancelled()) return;
        if (event.getPacketType() != PacketType.Play.Server.RESPAWN) return;
        var cfg = plugin.getPluginConfig();
        if (!cfg.isInterceptRespawn()) return;
        if (event.getServerVersion().isNewerThanOrEquals(ServerVersion.V_26_4)) return;

        User user = event.getUser();
        UUID uuid = user != null ? user.getUUID() : null;
        String name = user != null && user.getName() != null ? user.getName() : "unknown";

        long fakeSeed;
        if (cfg.isRotateOnRespawn()) {
            fakeSeed = uuid != null
                    ? plugin.getSeedManager().rotateSeed(uuid)
                    : plugin.getSeedManager().generateEphemeralSeed();
        } else {
            fakeSeed = plugin.getSeedManager().getOrCreateFakeSeed(uuid, cfg.isStealthMode());
        }

        try {
            WrapperPlayServerRespawn wrapper = new WrapperPlayServerRespawn(event);
            wrapper.setHashedSeed(fakeSeed);
            event.markForReEncode(true);

            DatabaseManager db = plugin.getDatabaseManager();
            if (db != null && cfg.isDatabaseLogEvents()) {
                db.logEvent(DatabaseManager.EventType.SEED_PACKET_SPOOFED,
                        uuid != null ? uuid.toString() : "", name, "respawn", "RESPAWN hashedSeed spoofed");
            }
        } catch (Exception e) {
            plugin.getLogger().warning("[AntiSeedCracker] Failed to spoof respawn seed for " + name + ": " + e.getMessage());
        }
    }
}
