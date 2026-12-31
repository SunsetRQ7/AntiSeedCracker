package me.sunsetrqsv.antiseedcracker.listeners;

import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;
import me.sunsetrqsv.antiseedcracker.database.DatabaseManager;
import me.sunsetrqsv.antiseedcracker.scheduler.FoliaSchedulerUtil;
import me.sunsetrqsv.antiseedcracker.util.PaperCompatBridge;
import me.sunsetrqsv.antiseedcracker.util.WorldMatcher;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.World.Environment;
import org.bukkit.block.Block;
import org.bukkit.boss.DragonBattle;
import org.bukkit.boss.DragonBattle.RespawnPhase;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Shuffles End obsidian pillar cap heights using exact vanilla {@code Math.floor} pillar
 * coordinates, adjusting the obsidian shaft, bedrock cap, and perched {@link EnderCrystal}
 * together so the visual pillar height matches the shuffled cap.
 */
public final class EndSpikeProtector implements Listener {

    private static final int[] VANILLA_HEIGHTS = {76, 79, 82, 85, 88, 91, 94, 97, 100, 103};
    private static final int CAP_MIN = 65;
    private static final int CAP_MAX = 120;

    private final AntiSeedCrackerPlugin plugin;
    private final NamespacedKey modifiedKey;
    private final Set<UUID> pollingWorlds = ConcurrentHashMap.newKeySet();

    public EndSpikeProtector(AntiSeedCrackerPlugin plugin) {
        this.plugin      = plugin;
        this.modifiedKey = new NamespacedKey(plugin, "asc_spike_modified");
    }

    /** Exact vanilla SpikeFeature center X/Z coordinates for pillar index 0..9. */
    public static int[] vanillaPillarCenter(int index) {
        double angle = 2.0 * (-Math.PI + (Math.PI / 10.0) * index);
        int x = (int) Math.floor(42.0 * Math.cos(angle));
        int z = (int) Math.floor(42.0 * Math.sin(angle));
        return new int[]{x, z};
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onWorldLoad(WorldLoadEvent event) {
        World world = event.getWorld();
        if (!shouldProcess(world)) return;
        triggerModification(world);
    }

    public void triggerModification(World world) {
        if (!shouldProcess(world)) return;
        FoliaSchedulerUtil.runAtChunk(plugin, world, 0, 0, () -> scheduleModification(world));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCrystalPlace(EntityPlaceEvent event) {
        if (event.getEntityType() != EntityType.END_CRYSTAL) return;
        World world = event.getEntity().getWorld();
        if (!shouldProcess(world)) return;
        if (!plugin.getPluginConfig().isEndSpikesModifyWorld()) return;

        Block placedOn = event.getBlock();
        if (placedOn == null || placedOn.getType() != Material.BEDROCK) return;
        if (Math.abs(placedOn.getX()) > 3 || Math.abs(placedOn.getZ()) > 3) return;

        UUID worldUid = world.getUID();
        if (!pollingWorlds.add(worldUid)) return;

        FoliaSchedulerUtil.runAtChunk(plugin, world, 0, 0,
                () -> schedulePollForRespawnEnd(worldUid, 0, false));
    }

    private boolean shouldProcess(World world) {
        if (world.getEnvironment() != Environment.THE_END) return false;
        if (!plugin.getPluginConfig().isEndSpikesEnabled()) return false;
        return WorldMatcher.matches(plugin.getPluginConfig().getEndSpikeWorlds(), world.getName(), PaperCompatBridge.getWorldKeyString(world), world.getUID());
    }

    private void scheduleModification(World world) {
        if (!plugin.getPluginConfig().isEndSpikesModifyWorld()) return;

        boolean alreadyModified = Boolean.TRUE.equals(world.getPersistentDataContainer()
                .get(modifiedKey, PersistentDataType.BOOLEAN));
        if (alreadyModified) return;

        DragonBattle battle = world.getEnderDragonBattle();
        RespawnPhase phase = (battle == null) ? null : battle.getRespawnPhase();
        if (phase == RespawnPhase.START
                || phase == RespawnPhase.PREPARING_TO_SUMMON_PILLARS
                || phase == RespawnPhase.SUMMONING_PILLARS
                || phase == RespawnPhase.SUMMONING_DRAGON) {
            UUID worldUid = world.getUID();
            if (pollingWorlds.add(worldUid)) {
                schedulePollForRespawnEnd(worldUid, 0, true);
            }
            return;
        }

        int[] targetHeights = Arrays.copyOf(VANILLA_HEIGHTS, VANILLA_HEIGHTS.length);
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        for (int i = targetHeights.length - 1; i > 0; i--) {
            int j = rng.nextInt(i + 1);
            int tmp = targetHeights[i];
            targetHeights[i] = targetHeights[j];
            targetHeights[j] = tmp;
        }

        AtomicInteger remaining = new AtomicInteger(VANILLA_HEIGHTS.length);
        AtomicInteger modifiedCount = new AtomicInteger(0);

        for (int i = 0; i < VANILLA_HEIGHTS.length; i++) {
            final int index = i;
            final int newHeight = targetHeights[i];
            int[] center = vanillaPillarCenter(index);
            int cx = center[0] >> 4;
            int cz = center[1] >> 4;

            FoliaSchedulerUtil.runAtChunk(plugin, world, cx, cz, () -> {
                if (adjustPillar(world, center[0], center[1], newHeight)) {
                    modifiedCount.incrementAndGet();
                }
                if (remaining.decrementAndGet() == 0 && modifiedCount.get() == VANILLA_HEIGHTS.length) {
                    FoliaSchedulerUtil.runAtChunk(plugin, world, 0, 0, () -> {
                        world.getPersistentDataContainer()
                                .set(modifiedKey, PersistentDataType.BOOLEAN, true);
                        DatabaseManager db = plugin.getDatabaseManager();
                        if (db != null && plugin.getPluginConfig().isDatabaseLogEvents()) {
                            db.logEvent(DatabaseManager.EventType.END_SPIKE_PROTECTED,
                                    "", "SYSTEM", world.getName(),
                                    "Shuffled " + modifiedCount.get() + "/10 End spike heights");
                        }
                    });
                }
            });
        }
    }

    private boolean adjustPillar(World world, int centerX, int centerZ, int newHeight) {
        int oldY = -1;
        for (int y = CAP_MAX; y >= CAP_MIN; y--) {
            if (world.getBlockAt(centerX, y, centerZ).getType() == Material.BEDROCK) {
                oldY = y;
                break;
            }
        }
        if (oldY < 0) return false;
        if (oldY == newHeight) return true;

        int radius = measureObsidianRadius(world, centerX, oldY - 1, centerZ);
        boolean hadCage = hasIronBarCage(world, centerX, oldY, centerZ);

        Location oldCapCenter = new Location(world, centerX + 0.5, oldY + 1.0, centerZ + 0.5);
        List<EnderCrystal> crystals = new ArrayList<>();
        for (Entity entity : world.getNearbyEntities(oldCapCenter, 1.5, 2.0, 1.5)) {
            if (entity instanceof EnderCrystal crystal) {
                crystals.add(crystal);
            }
        }

        // Clear any old iron-bar cage and fire above oldY before modifying the shaft.
        for (int y = oldY + 1; y <= Math.min(CAP_MAX + 5, oldY + 4); y++) {
            clearPillarLayer(world, centerX, y, centerZ, radius + 1);
        }
        world.getBlockAt(centerX, oldY, centerZ).setType(Material.OBSIDIAN, false);

        if (newHeight > oldY) {
            for (int y = oldY; y < newHeight; y++) {
                fillObsidianDisk(world, centerX, y, centerZ, radius);
            }
        } else {
            for (int y = newHeight + 1; y <= oldY; y++) {
                clearPillarLayer(world, centerX, y, centerZ, radius + 1);
            }
        }

        world.getBlockAt(centerX, newHeight, centerZ).setType(Material.BEDROCK, false);
        if (hadCage) {
            buildIronBarCage(world, centerX, newHeight, centerZ);
        }

        Location newCrystalLoc = new Location(world, centerX + 0.5, newHeight + 1.0, centerZ + 0.5);
        for (EnderCrystal crystal : crystals) {
            if (crystal.isValid()) {
                PaperCompatBridge.teleportAsync(crystal, newCrystalLoc);
            }
        }
        return true;
    }

    private static boolean isBlockAccessible(World world, int x, int z) {
        int cx = x >> 4;
        int cz = z >> 4;
        return world.isChunkLoaded(cx, cz) && PaperCompatBridge.isOwnedByCurrentRegion(world, cx, cz);
    }

    private static int measureObsidianRadius(World world, int cx, int y, int cz) {
        int best = 2;
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : dirs) {
            int r = 1;
            while (r <= 5
                    && isBlockAccessible(world, cx + d[0] * r, cz + d[1] * r)
                    && world.getBlockAt(cx + d[0] * r, y, cz + d[1] * r).getType() == Material.OBSIDIAN) {
                r++;
            }
            best = Math.max(best, r - 1);
        }
        return Math.min(5, best);
    }

    private static void fillObsidianDisk(World world, int cx, int y, int cz, int radius) {
        int rSq = radius * radius + 1;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz <= rSq && isBlockAccessible(world, cx + dx, cz + dz)) {
                    Block b = world.getBlockAt(cx + dx, y, cz + dz);
                    if (b.getType() == Material.AIR || b.getType() == Material.IRON_BARS) {
                        b.setType(Material.OBSIDIAN, false);
                    }
                }
            }
        }
    }

    private static boolean hasIronBarCage(World world, int cx, int capY, int cz) {
        return (isBlockAccessible(world, cx + 2, cz) && world.getBlockAt(cx + 2, capY + 1, cz).getType() == Material.IRON_BARS)
                || (isBlockAccessible(world, cx - 2, cz) && world.getBlockAt(cx - 2, capY + 1, cz).getType() == Material.IRON_BARS)
                || (isBlockAccessible(world, cx, cz + 2) && world.getBlockAt(cx, capY + 1, cz + 2).getType() == Material.IRON_BARS)
                || (isBlockAccessible(world, cx, cz - 2) && world.getBlockAt(cx, capY + 1, cz - 2).getType() == Material.IRON_BARS)
                || (isBlockAccessible(world, cx, cz) && world.getBlockAt(cx, capY + 3, cz).getType() == Material.IRON_BARS);
    }

    private static void buildIronBarCage(World world, int cx, int capY, int cz) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                boolean isWall = Math.abs(dx) == 2 || Math.abs(dz) == 2;
                for (int dy = 1; dy <= 3; dy++) {
                    if ((isWall || dy == 3) && isBlockAccessible(world, cx + dx, cz + dz)) {
                        world.getBlockAt(cx + dx, capY + dy, cz + dz).setType(Material.IRON_BARS, true);
                    }
                }
            }
        }
    }

    private static void clearPillarLayer(World world, int cx, int y, int cz, int radius) {
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (!isBlockAccessible(world, cx + dx, cz + dz)) continue;
                Block b = world.getBlockAt(cx + dx, y, cz + dz);
                Material type = b.getType();
                if (type == Material.OBSIDIAN || type == Material.IRON_BARS || type == Material.FIRE) {
                    b.setType(Material.AIR, false);
                }
            }
        }
    }

    private void schedulePollForRespawnEnd(UUID worldUid, int attemptCount, boolean sawSummoning) {
        if (!pollingWorlds.contains(worldUid)) return;
        World world = Bukkit.getWorld(worldUid);
        if (world == null) {
            pollingWorlds.remove(worldUid);
            return;
        }
        if (attemptCount > 300) {
            pollingWorlds.remove(worldUid);
            if (sawSummoning) {
                scheduleModification(world);
            }
            return;
        }
        FoliaSchedulerUtil.runAtChunkDelayed(plugin, world, 0, 0, () -> {
            World liveWorld = Bukkit.getWorld(worldUid);
            if (liveWorld == null || !pollingWorlds.contains(worldUid)) {
                pollingWorlds.remove(worldUid);
                return;
            }
            DragonBattle battle = liveWorld.getEnderDragonBattle();
            RespawnPhase phase = (battle == null) ? null : battle.getRespawnPhase();
            boolean summoning = phase == RespawnPhase.START
                    || phase == RespawnPhase.PREPARING_TO_SUMMON_PILLARS
                    || phase == RespawnPhase.SUMMONING_PILLARS
                    || phase == RespawnPhase.SUMMONING_DRAGON;
            if (summoning) {
                if (!sawSummoning) {
                    liveWorld.getPersistentDataContainer().set(modifiedKey, PersistentDataType.BOOLEAN, false);
                }
                schedulePollForRespawnEnd(worldUid, attemptCount + 1, true);
            } else if (sawSummoning) {
                pollingWorlds.remove(worldUid);
                scheduleModification(liveWorld);
            } else if (attemptCount < 10) {
                // Grace window (10s) for player to finish placing the remaining 3 End crystals.
                schedulePollForRespawnEnd(worldUid, attemptCount + 1, false);
            } else {
                // No dragon respawn actually started; avoid spam-reshuffling pillars on a single crystal.
                pollingWorlds.remove(worldUid);
            }
        }, 20L);
    }

    public void forgetWorld(UUID worldUid) {
        pollingWorlds.remove(worldUid);
    }

    public void unregister() {
        pollingWorlds.clear();
        HandlerList.unregisterAll(this);
    }
}
