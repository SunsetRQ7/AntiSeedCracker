package me.sunsetrqsv.antiseedcracker.listeners;

import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;
import org.bukkit.entity.EntityType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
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
    public void onSlimeSpawn(CreatureSpawnEvent event) {
        if (!plugin.getPluginConfig().isSlimeChunkObfuscationEnabled()) return;
        if (event.getEntityType() != EntityType.SLIME) return;
        if (event.getSpawnReason() != CreatureSpawnEvent.SpawnReason.NATURAL) return;
        if (event.getLocation().getBlockY() >= SLIME_CHUNK_MAX_Y) return;
        if (!plugin.getPluginConfig().getSlimeChunkObfuscationWorlds()
                .contains(event.getEntity().getWorld().getName())) return;

        event.setCancelled(true);
    }

    public void unregister() {
        HandlerList.unregisterAll(this);
    }
}
