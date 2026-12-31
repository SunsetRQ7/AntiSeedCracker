package me.sunsetrqsv.antiseedcracker.packets;

import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.event.UserDisconnectEvent;
import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerOpenWindow;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerWindowProperty;
import me.sunsetrqsv.antiseedcracker.common.AntiSeedCrackerRuntime;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * Netty-native state machine that masks enchanting table property ID 3 (the client-side SGA
 * glyph seed derived from {@code xpSeed & 0xFFFFFFF0}) in {@code WINDOW_PROPERTY} packets
 * strictly for the currently open Enchanting Table {@code containerId}.
 *
 * <p>Accounts for MC 1.21.0-26.3 ({@code minecraft:enchantment} menu ID 13) and MC 26.4+
 * ({@code minecraft:jukebox} inserted at ID 8, shifting {@code minecraft:enchantment} to ID 14).
 */
public final class EnchantmentPacketInterceptor extends PacketListenerAbstract {

    private static final int ENCHANT_SEED_PROPERTY_ID    = 3;
    private static final int MENU_ID_ENCHANTMENT_PRE_264 = 13;
    private static final int MENU_ID_ENCHANTMENT_264     = 14;

    private final AntiSeedCrackerRuntime runtime;
    private final Map<UUID, Integer> openEnchantContainers = new ConcurrentHashMap<>();
    private final LongAdder maskedPacketCount = new LongAdder();

    public EnchantmentPacketInterceptor(AntiSeedCrackerRuntime runtime) {
        super(PacketListenerPriority.HIGHEST);
        this.runtime = runtime;
    }

    public static int enchantmentMenuTypeId(ServerVersion serverVersion) {
        if (serverVersion != null && serverVersion.isNewerThanOrEquals(ServerVersion.V_26_4)) {
            return MENU_ID_ENCHANTMENT_264;
        }
        return MENU_ID_ENCHANTMENT_PRE_264;
    }

    /** Pure Netty property-3 masking transform used both live and by {@code /asc verify}. */
    public static short maskEnchantSeed(int rawValue, long sessionSalt) {
        long mixed = (((short) rawValue) ^ sessionSalt) * 0x9E3779B97F4A7C15L;
        return (short) ((mixed >>> 48) & 0xFFF0);
    }

    public long getMaskedPacketCount() {
        return maskedPacketCount.sum();
    }

    public void removePlayer(UUID uuid) {
        if (uuid != null) {
            openEnchantContainers.remove(uuid);
        }
    }

    public void clearAll() {
        openEnchantContainers.clear();
    }

    @Override
    public void onUserDisconnect(UserDisconnectEvent event) {
        User user = event.getUser();
        if (user != null && user.getUUID() != null) {
            openEnchantContainers.remove(user.getUUID());
        }
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        if (event.isCancelled()) return;
        var packetType = event.getPacketType();
        if (packetType != PacketType.Play.Server.OPEN_WINDOW
                && packetType != PacketType.Play.Server.WINDOW_PROPERTY
                && packetType != PacketType.Play.Server.CLOSE_WINDOW
                && packetType != PacketType.Play.Server.JOIN_GAME
                && packetType != PacketType.Play.Server.RESPAWN) {
            return;
        }

        User user = event.getUser();
        UUID uuid = user != null ? user.getUUID() : null;
        if (uuid == null) return;

        if (packetType == PacketType.Play.Server.OPEN_WINDOW) {
            handleOpenWindow(event, uuid);
        } else if (packetType == PacketType.Play.Server.CLOSE_WINDOW
                || packetType == PacketType.Play.Server.JOIN_GAME
                || packetType == PacketType.Play.Server.RESPAWN) {
            openEnchantContainers.remove(uuid);
        } else if (packetType == PacketType.Play.Server.WINDOW_PROPERTY) {
            handleWindowProperty(event, uuid);
        }
    }

    private void handleOpenWindow(PacketSendEvent event, UUID uuid) {
        var cfg = runtime.getCoreConfig();
        if (!cfg.isEnchantmentRngEnabled() || !cfg.isMaskEnchantWindowProperty()) return;
        try {
            WrapperPlayServerOpenWindow wrapper = new WrapperPlayServerOpenWindow(event);
            int expectedTypeId = enchantmentMenuTypeId(event.getServerVersion());
            if (wrapper.getType() == expectedTypeId) {
                openEnchantContainers.put(uuid, wrapper.getContainerId());
            } else {
                openEnchantContainers.remove(uuid);
            }
            event.setLastUsedWrapper(null);
        } catch (Exception e) {
            event.setLastUsedWrapper(null);
            openEnchantContainers.remove(uuid);
            runtime.getLogger().fine("[ASC] EnchantmentPacketInterceptor OPEN_WINDOW skipped: " + e.getMessage());
        }
    }

    private void handleWindowProperty(PacketSendEvent event, UUID uuid) {
        var cfg = runtime.getCoreConfig();
        if (!cfg.isEnchantmentRngEnabled() || !cfg.isMaskEnchantWindowProperty()) return;

        Integer trackedContainerId = openEnchantContainers.get(uuid);
        if (trackedContainerId == null) return;

        try {
            WrapperPlayServerWindowProperty wrapper = new WrapperPlayServerWindowProperty(event);
            if (wrapper.getContainerId() != trackedContainerId || wrapper.getId() != ENCHANT_SEED_PROPERTY_ID) {
                event.setLastUsedWrapper(null);
                return;
            }

            short masked = maskEnchantSeed(wrapper.getValue(), runtime.getSeedManager().getSessionSalt());
            wrapper.setValue(masked);
            event.markForReEncode(true);
            maskedPacketCount.increment();
        } catch (Exception e) {
            event.setLastUsedWrapper(null);
            event.markForReEncode(false);
            runtime.getLogger().fine("[ASC] EnchantmentPacketInterceptor WINDOW_PROPERTY skipped: " + e.getMessage());
        }
    }
}
