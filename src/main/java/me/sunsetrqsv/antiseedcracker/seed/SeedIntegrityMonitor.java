package me.sunsetrqsv.antiseedcracker.seed;

import org.bukkit.World;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

public final class SeedIntegrityMonitor {

    private final Map<UUID, Long> firstObservedSeed = new ConcurrentHashMap<>();
    private final Logger logger;

    public SeedIntegrityMonitor(Logger logger) {
        this.logger = logger;
    }

    public void check(Iterable<World> worlds) {
        for (World world : worlds) {
            long current = world.getSeed();
            Long baseline = firstObservedSeed.putIfAbsent(world.getUID(), current);
            if (baseline != null && baseline != current) {
                logger.warning("[AntiSeedCracker] Seed integrity drift detected for world '"
                        + world.getName() + "' - generation seed changed after startup. "
                        + "AntiSeedCracker never mutates world seeds; another plugin or tool "
                        + "is modifying worldgen state.");
                firstObservedSeed.put(world.getUID(), current);
            }
        }
    }

    public void forgetWorld(UUID worldUID) {
        firstObservedSeed.remove(worldUID);
    }
}
