package me.sunsetrqsv.antiseedcracker.listeners;

import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;
import org.bukkit.entity.EntityType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import com.destroystokyo.paper.event.entity.PreCreatureSpawnEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;

/**
 * Cancels underground natural slime spawns (Y &lt; 40) in configured worlds so slime-chunk
 * sampling tools receive no signal, while preserving normal surface Swamp slime spawns.
 */
public final class SlimeChunkObfuscator implements Listener {

    private static final int SLIME_CHUNK_MAX_Y = 40;

    private final AntiSeedCrackerPlugin plugin;

    public SlimeChunkObfuscator(AntiSeedCrackerPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSlimePreSpawn(PreCreatureSpawnEvent event) {
        if (!plugin.getPluginConfig().isSlimeChunkObfuscationEnabled()) return;
        if (event.getType() != EntityType.SLIME) return;
        if (event.getReason() != CreatureSpawnEvent.SpawnReason.NATURAL) return;
        var loc = event.getSpawnLocation();
        if (loc.getBlockY() >= SLIME_CHUNK_MAX_Y) return;
        if (loc.getWorld() == null || !plugin.getPluginConfig().getSlimeChunkObfuscationWorlds()
                .contains(loc.getWorld().getName())) return;

        event.setCancelled(true);
    }

    public void unregister() {
        HandlerList.unregisterAll(this);
    }
}
