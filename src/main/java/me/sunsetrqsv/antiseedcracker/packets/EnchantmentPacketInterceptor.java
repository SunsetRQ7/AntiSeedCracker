package me.sunsetrqsv.antiseedcracker.packets;

import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerWindowProperty;
import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;

/**
 * Masks enchanting table property ID 3 (the client-side SGA glyph seed derived from
 * {@code xpSeed & 0xFFFFFFF0}) in {@code WINDOW_PROPERTY} packets. Does not alter XP level
 * requirements (IDs 0–2) or hover enchantment clues (IDs 4–9).
 */
public final class EnchantmentPacketInterceptor extends PacketListenerAbstract {

    private static final int ENCHANT_SEED_PROPERTY_ID = 3;

    private final AntiSeedCrackerPlugin plugin;

    public EnchantmentPacketInterceptor(AntiSeedCrackerPlugin plugin) {
        super(PacketListenerPriority.HIGHEST);
        this.plugin = plugin;
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        if (event.isCancelled()) return;
        if (event.getPacketType() != PacketType.Play.Server.WINDOW_PROPERTY) return;

        var cfg = plugin.getPluginConfig();
        if (!cfg.isEnchantmentRngEnabled() || !cfg.isMaskEnchantWindowProperty()) return;

        try {
            WrapperPlayServerWindowProperty wrapper = new WrapperPlayServerWindowProperty(event);
            if (wrapper.getId() != ENCHANT_SEED_PROPERTY_ID) return;

            long mixed = (wrapper.getValue() ^ plugin.getSeedManager().getSessionSalt()) * 0x9E3779B97F4A7C15L;
            short masked = (short) ((mixed >>> 48) & 0xFFF0);
            wrapper.setValue(masked);
            event.markForReEncode(true);
        } catch (Exception e) {
            plugin.getLogger().fine("[ASC] EnchantmentPacketInterceptor skipped: " + e.getMessage());
        }
    }
}
