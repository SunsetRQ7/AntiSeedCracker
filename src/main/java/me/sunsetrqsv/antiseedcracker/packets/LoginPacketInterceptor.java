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

public final class LoginPacketInterceptor extends PacketListenerAbstract {

    private final AntiSeedCrackerPlugin plugin;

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

        boolean stealthStable = cfg.isStealthMode() && !cfg.isRotateOnRespawn();
        long fakeSeed = plugin.getSeedManager().getOrCreateFakeSeed(uuid, stealthStable);

        try {
            WrapperPlayServerJoinGame wrapper = new WrapperPlayServerJoinGame(event);
            wrapper.setHashedSeed(fakeSeed);
            event.markForReEncode(true);

            DatabaseManager db = plugin.getDatabaseManager();
            if (db != null && cfg.isDatabaseLogEvents()) {
                db.logEvent(DatabaseManager.EventType.SEED_PACKET_SPOOFED,
                        uuid != null ? uuid.toString() : "", name, "login", "JOIN_GAME hashedSeed spoofed");
            }
        } catch (Exception e) {
            plugin.getLogger().warning("[AntiSeedCracker] Failed to spoof login seed for " + name + ": " + e.getMessage());
        }
    }
}
