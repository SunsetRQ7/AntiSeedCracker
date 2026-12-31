package me.sunsetrqsv.antiseedcracker.listeners;

import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;
import me.sunsetrqsv.antiseedcracker.database.DatabaseManager;
import me.sunsetrqsv.antiseedcracker.scheduler.FoliaSchedulerUtil;
import me.sunsetrqsv.antiseedcracker.util.PaperCompatBridge;
import me.sunsetrqsv.antiseedcracker.util.WorldMatcher;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.generator.structure.GeneratedStructure;
import org.bukkit.generator.structure.Structure;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;

import java.util.Collection;

public final class EndCityProtector implements Listener {

    private final NamespacedKey modifiedKey;
    private final AntiSeedCrackerPlugin plugin;

    public EndCityProtector(AntiSeedCrackerPlugin plugin) {
        this.plugin      = plugin;
        this.modifiedKey = new NamespacedKey(plugin, "asc_city_modified");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChunkLoad(ChunkLoadEvent event) {
        if (!plugin.getPluginConfig().isEndCitiesEnabled()) return;

        World world = event.getWorld();
        String worldName = world.getName();
        if (!WorldMatcher.matches(plugin.getPluginConfig().getEndCityWorlds(), worldName, PaperCompatBridge.getWorldKeyString(world), world.getUID())) return;

        Chunk chunk = event.getChunk();
        PersistentDataContainer pdc = chunk.getPersistentDataContainer();
        if (pdc.has(modifiedKey, PersistentDataType.BYTE)) return;

        FoliaSchedulerUtil.runAtChunk(plugin, chunk.getWorld(), chunk.getX(), chunk.getZ(), () -> {
            if (!chunk.isLoaded()) return;

            try {
                Collection<GeneratedStructure> structures = chunk.getStructures(Structure.END_CITY);
                if (structures.isEmpty()) {
                    chunk.getPersistentDataContainer()
                            .set(modifiedKey, PersistentDataType.BYTE, (byte) 1);
                    return;
                }

                if (plugin.getPluginConfig().isEndCitiesModifyWorld()) {
                    int replaced = 0;
                    for (GeneratedStructure structure : structures) {
                        replaced += replaceGlassInBounds(chunk, structure.getBoundingBox());
                    }
                    chunk.getPersistentDataContainer()
                            .set(modifiedKey, PersistentDataType.BYTE, (byte) 1);

                    if (replaced > 0) {
                        DatabaseManager db = plugin.getDatabaseManager();
                        if (db != null && plugin.getPluginConfig().isDatabaseLogEvents()) {
                            db.logEvent(DatabaseManager.EventType.END_CITY_PROTECTED,
                                    "", "SYSTEM", worldName,
                                    "Replaced " + replaced + " glass blocks at chunk ("
                                            + chunk.getX() + "," + chunk.getZ() + ")");
                        }
                    }
                }
            } catch (Exception e) {
                plugin.getLogger().warning("EndCityProtector scan error"
                        + " at chunk (" + chunk.getX() + "," + chunk.getZ() + "): " + e.getMessage());
            }
        });
    }

    private static int replaceGlassInBounds(Chunk chunk, BoundingBox bounds) {
        World world = chunk.getWorld();
        int minY  = Math.max(world.getMinHeight(), (int) Math.floor(bounds.getMinY()));
        int maxY  = Math.min(world.getMaxHeight() - 1, (int) Math.ceil(bounds.getMaxY()));
        int baseX = chunk.getX() << 4;
        int baseZ = chunk.getZ() << 4;
        int minX  = Math.max(baseX,      (int) Math.floor(bounds.getMinX()));
        int maxX  = Math.min(baseX + 15, (int) Math.ceil(bounds.getMaxX()));
        int minZ  = Math.max(baseZ,      (int) Math.floor(bounds.getMinZ()));
        int maxZ  = Math.min(baseZ + 15, (int) Math.ceil(bounds.getMaxZ()));

        int count = 0;
        for (int x = minX; x <= maxX; x++) {
            int localX = x & 15;
            for (int z = minZ; z <= maxZ; z++) {
                int localZ = z & 15;
                for (int y = minY; y <= maxY; y++) {
                    Block block = chunk.getBlock(localX, y, localZ);
                    if (block.getType() == Material.MAGENTA_STAINED_GLASS) {
                        block.setType(Material.PURPUR_BLOCK, false);
                        count++;
                    }
                }
            }
        }
        return count;
    }

    public void unregister() {
        HandlerList.unregisterAll(this);
    }
}
