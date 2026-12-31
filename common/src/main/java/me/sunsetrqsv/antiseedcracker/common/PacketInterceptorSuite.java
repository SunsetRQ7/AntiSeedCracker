package me.sunsetrqsv.antiseedcracker.common;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerCommon;
import me.sunsetrqsv.antiseedcracker.packets.AntiEspInterceptor;
import me.sunsetrqsv.antiseedcracker.packets.EnchantmentPacketInterceptor;
import me.sunsetrqsv.antiseedcracker.packets.GlobalSoundCoordInterceptor;
import me.sunsetrqsv.antiseedcracker.packets.LoginPacketInterceptor;
import me.sunsetrqsv.antiseedcracker.packets.MapSeedInterceptor;
import me.sunsetrqsv.antiseedcracker.packets.RespawnPacketInterceptor;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Shared lifecycle manager for all 6 PacketEvents Netty interceptors used by Sponge
 * and non-Bukkit platform entrypoints.
 */
public final class PacketInterceptorSuite {

    private final List<PacketListenerCommon> registered = new ArrayList<>(6);
    private final EnchantmentPacketInterceptor enchantmentInterceptor;
    private final GlobalSoundCoordInterceptor soundInterceptor;
    private final MapSeedInterceptor mapInterceptor;
    private final AntiEspInterceptor antiEspInterceptor;
    private final LoginPacketInterceptor loginInterceptor;
    private final RespawnPacketInterceptor respawnInterceptor;
    private volatile boolean active;

    public PacketInterceptorSuite(AntiSeedCrackerRuntime runtime) {
        this.loginInterceptor = new LoginPacketInterceptor(runtime);
        this.respawnInterceptor = new RespawnPacketInterceptor(runtime);
        this.mapInterceptor = new MapSeedInterceptor(runtime);
        this.enchantmentInterceptor = new EnchantmentPacketInterceptor(runtime);
        this.soundInterceptor = new GlobalSoundCoordInterceptor(runtime);
        this.antiEspInterceptor = new AntiEspInterceptor(runtime);
    }

    public synchronized void registerAll() {
        if (active) return;
        var eventManager = PacketEvents.getAPI().getEventManager();
        registered.add(eventManager.registerListener(loginInterceptor));
        registered.add(eventManager.registerListener(respawnInterceptor));
        registered.add(eventManager.registerListener(mapInterceptor));
        registered.add(eventManager.registerListener(enchantmentInterceptor));
        registered.add(eventManager.registerListener(soundInterceptor));
        registered.add(eventManager.registerListener(antiEspInterceptor));
        active = true;
    }

    public synchronized void unregisterAll() {
        if (!active) return;
        active = false;
        try {
            var eventManager = PacketEvents.getAPI().getEventManager();
            for (PacketListenerCommon listener : registered) {
                if (listener != null) {
                    eventManager.unregisterListener(listener);
                }
            }
        } catch (Throwable ignored) { }
        registered.clear();
        enchantmentInterceptor.clearAll();
        soundInterceptor.clearAll();
        mapInterceptor.clearTrackedMapIds();
        antiEspInterceptor.clearAll();
    }

    public void registerPlayerEntityId(UUID playerUuid, int entityId) {
        antiEspInterceptor.registerPlayerEntityId(playerUuid, entityId);
    }

    public void updatePlayerPosition(UUID playerUuid, int blockX, int blockY, int blockZ) {
        soundInterceptor.updatePlayerPosition(playerUuid, blockX, blockY, blockZ);
    }

    public void removePlayer(UUID playerUuid) {
        if (playerUuid == null) return;
        enchantmentInterceptor.removePlayer(playerUuid);
        soundInterceptor.removePlayer(playerUuid);
        antiEspInterceptor.removePlayer(playerUuid);
    }

    public boolean isActive() {
        return active;
    }
}
