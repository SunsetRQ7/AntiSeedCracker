package me.sunsetrqsv.antiseedcracker.listeners;

import com.destroystokyo.paper.event.entity.PreCreatureSpawnEvent;
import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;
import me.sunsetrqsv.antiseedcracker.util.PaperCompatBridge;
import me.sunsetrqsv.antiseedcracker.util.PlatformUtil;
import me.sunsetrqsv.antiseedcracker.util.WorldMatcher;
import org.bukkit.Location;
import org.bukkit.entity.EntityType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;

/**
 * Cancels underground natural slime spawns (Y &lt; 40) in configured worlds so slime-chunk
 * sampling tools receive no signal, while preserving normal surface Swamp slime spawns.
 * Uses Paper's PreCreatureSpawnEvent when available and falls back to Bukkit's CreatureSpawnEvent
 * on Spigot/CraftBukkit.
 */
public final class SlimeChunkObfuscator implements Listener {

    private static final int SLIME_CHUNK_MAX_Y = 40;
    private static final boolean HAS_PRE_SPAWN =
            PlatformUtil.classExists("com.destroystokyo.paper.event.entity.PreCreatureSpawnEvent");

    private final AntiSeedCrackerPlugin plugin;
    private final Listener activeBridge;

    public SlimeChunkObfuscator(AntiSeedCrackerPlugin plugin) {
        this.plugin = plugin;
        this.activeBridge = HAS_PRE_SPAWN ? new PaperPreSpawnBridge(this) : new BukkitSpawnBridge(this);
        plugin.getServer().getPluginManager().registerEvents(activeBridge, plugin);
    }

    boolean shouldCancelSlimeSpawn(EntityType type, CreatureSpawnEvent.SpawnReason reason, Location loc) {
        if (!plugin.getPluginConfig().isSlimeChunkObfuscationEnabled()) return false;
        if (type != EntityType.SLIME) return false;
        if (reason != CreatureSpawnEvent.SpawnReason.NATURAL) return false;
        if (loc == null || loc.getBlockY() >= SLIME_CHUNK_MAX_Y) return false;
        var world = loc.getWorld();
        return world != null
                && WorldMatcher.matches(plugin.getPluginConfig().getSlimeChunkObfuscationWorlds(),
                        world.getName(), PaperCompatBridge.getWorldKeyString(world), world.getUID());
    }

    public void unregister() {
        HandlerList.unregisterAll(this);
        if (activeBridge != null) {
            HandlerList.unregisterAll(activeBridge);
        }
    }

    private static final class PaperPreSpawnBridge implements Listener {
        private final SlimeChunkObfuscator owner;
        PaperPreSpawnBridge(SlimeChunkObfuscator owner) { this.owner = owner; }

        @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
        public void onSlimePreSpawn(PreCreatureSpawnEvent event) {
            if (owner.shouldCancelSlimeSpawn(event.getType(), event.getReason(), event.getSpawnLocation())) {
                event.setCancelled(true);
            }
        }
    }

    private static final class BukkitSpawnBridge implements Listener {
        private final SlimeChunkObfuscator owner;
        BukkitSpawnBridge(SlimeChunkObfuscator owner) { this.owner = owner; }

        @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
        public void onSlimeSpawn(CreatureSpawnEvent event) {
            if (owner.shouldCancelSlimeSpawn(event.getEntityType(), event.getSpawnReason(), event.getLocation())) {
                event.setCancelled(true);
            }
        }
    }
}
