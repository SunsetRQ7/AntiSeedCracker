package me.sunsetrqsv.antiseedcracker.listeners;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;
import me.sunsetrqsv.antiseedcracker.database.DatabaseManager;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.generator.structure.GeneratedStructure;
import org.bukkit.generator.structure.Structure;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.util.BoundingBox;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Passive, alert-only structure reconnaissance monitor with zero gameplay friction.
 * Combines structure count, canonical distinct-type diversity, SeedCrackerX information-gain bit
 * weights, path straightness (tortuosity) with cardinal/diagonal highway discounting, and targeted
 * navigation-item discounting (holding Eye of Ender discounts only strongholds; holding a map
 * halves bit weights instead of blindly disabling monitoring).
 */
public final class StructureReconMonitor implements Listener {

    private static final int    MAX_VISITED_PER_PLAYER         = 512;
    private static final int    MAX_CACHED_CHUNKS_PER_WORLD    = 16_384;
    private static final int    NETHER_ROOF_Y                  = 128;
    private static final double MAX_CONTINUOUS_STEP_BLOCKS     = 32.0;
    private static final double HIGHWAY_STRAIGHTNESS_THRESHOLD = 0.94;
    private static final double HIGHWAY_ANGLE_TOLERANCE_DEG    = 5.0;
    private static final int    HIGHWAY_MIN_BITS_TO_ALERT      = 48;

    private record StructureId(UUID worldUid, String structureKey, int minX, int minZ) {}
    private record TimedVisit(long timestampMs, String structureKey, int x, int z, int bitWeight) {}

    private final AntiSeedCrackerPlugin plugin;
    private final Registry<Structure> structureRegistry;
    private final Set<Structure> trackedStructures;

    private final Map<UUID, Set<StructureId>>             visitedStructures = new ConcurrentHashMap<>();
    private final Map<UUID, Deque<TimedVisit>>            visitHistory      = new ConcurrentHashMap<>();
    private final Map<UUID, Long>                         lastAlertMs       = new ConcurrentHashMap<>();
    private final Map<UUID, Long>                         teleportGraceEnd  = new ConcurrentHashMap<>();
    private final Map<UUID, Map<Long, List<StructureId>>> chunkCache        = new ConcurrentHashMap<>();

    public StructureReconMonitor(AntiSeedCrackerPlugin plugin) {
        this.plugin = plugin;
        this.structureRegistry = RegistryAccess.registryAccess().getRegistry(RegistryKey.STRUCTURE);
        this.trackedStructures = resolveTrackedStructures(
                plugin, structureRegistry, plugin.getPluginConfig().getStructureReconTrackedStructures());
    }

    private static Set<Structure> resolveTrackedStructures(
            AntiSeedCrackerPlugin plugin, Registry<Structure> registry, List<String> names) {
        Set<Structure> set = new HashSet<>();
        for (String name : names) {
            String key = name.trim().toLowerCase(Locale.ROOT);
            if (key.isEmpty()) continue;
            if (key.contains(":")) key = key.substring(key.indexOf(':') + 1);
            Structure structure = registry.get(NamespacedKey.minecraft(key));
            if (structure == null) {
                plugin.getLogger().warning("[AntiSeedCracker] Unknown tracked structure '" + name + "', skipping.");
                continue;
            }
            set.add(structure);
        }
        return set;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        int graceSec = plugin.getPluginConfig().getStructureReconTeleportGraceSeconds();
        if (graceSec <= 0) return;

        TeleportCause cause = event.getCause();
        if (cause == TeleportCause.NETHER_PORTAL
                || cause == TeleportCause.END_PORTAL
                || cause == TeleportCause.END_GATEWAY
                || cause == TeleportCause.CHORUS_FRUIT
                || cause == TeleportCause.ENDER_PEARL
                || cause == TeleportCause.COMMAND
                || cause == TeleportCause.PLUGIN) {
            teleportGraceEnd.put(event.getPlayer().getUniqueId(),
                    System.currentTimeMillis() + (graceSec * 1000L));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (!event.hasChangedBlock()) return;

        var cfg = plugin.getPluginConfig();
        if (!cfg.isStructureReconMonitorEnabled()) return;

        var from = event.getFrom();
        var to   = event.getTo();
        World toWorld = to.getWorld();
        if (toWorld == null || from.getWorld() != toWorld) return;

        int fromChunkX = from.getBlockX() >> 4;
        int fromChunkZ = from.getBlockZ() >> 4;
        int toChunkX   = to.getBlockX() >> 4;
        int toChunkZ   = to.getBlockZ() >> 4;
        if (fromChunkX == toChunkX && fromChunkZ == toChunkZ) return;

        // Ignore large discontinuous jumps (e.g. plugin warps, /rtp, waystones) and Nether roof travel.
        if (Math.abs(from.getX() - to.getX()) > MAX_CONTINUOUS_STEP_BLOCKS
                || Math.abs(from.getZ() - to.getZ()) > MAX_CONTINUOUS_STEP_BLOCKS) {
            return;
        }
        if (toWorld.getEnvironment() == World.Environment.NETHER && to.getBlockY() >= NETHER_ROOF_Y) {
            return;
        }

        Player player = event.getPlayer();
        if (player.hasPermission("antiseedcracker.bypass.recon")) return;
        if (cfg.isStructureReconIgnoreCreativeAndSpectator()) {
            GameMode gm = player.getGameMode();
            if (gm == GameMode.CREATIVE || gm == GameMode.SPECTATOR) return;
        }

        UUID uuid = player.getUniqueId();
        Long graceUntil = teleportGraceEnd.get(uuid);
        if (graceUntil != null && System.currentTimeMillis() < graceUntil) return;

        boolean holdingEye = isHoldingMaterial(player, Material.ENDER_EYE);
        boolean holdingMap = isHoldingMap(player);

        UUID worldUid = toWorld.getUID();
        long chunkKey = packChunkKey(toChunkX, toChunkZ);

        Map<Long, List<StructureId>> worldCache = chunkCache.computeIfAbsent(
                worldUid, k -> new ConcurrentHashMap<>());
        List<StructureId> found = worldCache.get(chunkKey);
        if (found == null) {
            if (!toWorld.isChunkLoaded(toChunkX, toChunkZ)) return;
            Chunk chunk = to.getChunk();
            Collection<GeneratedStructure> structures;
            try {
                structures = chunk.getStructures();
            } catch (Exception e) {
                return;
            }
            List<StructureId> matches = new ArrayList<>();
            for (GeneratedStructure s : structures) {
                if (trackedStructures.contains(s.getStructure())) {
                    BoundingBox bb = s.getBoundingBox();
                    NamespacedKey regKey = structureRegistry.getKey(s.getStructure());
                    String key = regKey != null ? regKey.getKey() : s.getStructure().toString();
                    matches.add(new StructureId(
                            worldUid, key,
                            (int) Math.floor(bb.getMinX()),
                            (int) Math.floor(bb.getMinZ())));
                }
            }
            found = matches.isEmpty() ? List.of() : List.copyOf(matches);
            if (worldCache.size() >= MAX_CACHED_CHUNKS_PER_WORLD) {
                evictQuarter(worldCache.keySet(), MAX_CACHED_CHUNKS_PER_WORLD / 4);
            }
            worldCache.put(chunkKey, found);
        }
        if (found.isEmpty()) return;

        Set<StructureId> visited = visitedStructures.computeIfAbsent(
                uuid, k -> ConcurrentHashMap.newKeySet());
        if (visited.size() >= MAX_VISITED_PER_PLAYER) {
            evictQuarter(visited, MAX_VISITED_PER_PLAYER / 4);
        }

        List<StructureId> newlyVisited = new ArrayList<>();
        for (StructureId id : found) {
            if (holdingEye && "stronghold".equalsIgnoreCase(id.structureKey())) {
                continue;
            }
            if (visited.add(id)) {
                newlyVisited.add(id);
            }
        }
        if (newlyVisited.isEmpty()) return;

        int  windowSeconds    = cfg.getStructureReconWindowSeconds();
        int  threshold        = cfg.getStructureReconThreshold();
        int  minDistinctTypes = cfg.getStructureReconMinDistinctTypes();
        long cooldownMs       = cfg.getStructureReconAlertCooldownSeconds() * 1000L;
        long now              = System.currentTimeMillis();
        long windowStart      = now - (windowSeconds * 1000L);

        Deque<TimedVisit> history = visitHistory.computeIfAbsent(uuid, k -> new ArrayDeque<>());
        boolean flagged = false;
        int visitCount = 0;
        int distinctTypeCount = 0;
        int totalBits = 0;
        double straightness = 0.0;

        synchronized (history) {
            for (StructureId id : newlyVisited) {
                int weight = structureBitWeight(id.structureKey());
                if (holdingMap) {
                    weight = Math.max(1, weight / 2);
                }
                history.addLast(new TimedVisit(
                        now, canonicalStructureCategory(id.structureKey()), id.minX(), id.minZ(), weight));
            }
            while (!history.isEmpty() && history.peekFirst().timestampMs() < windowStart) {
                history.pollFirst();
            }
            if (history.size() >= threshold) {
                Set<String> typesInWindow = new HashSet<>();
                List<int[]> coords = new ArrayList<>(history.size());
                int bits = 0;
                for (TimedVisit v : history) {
                    typesInWindow.add(v.structureKey());
                    coords.add(new int[]{v.x(), v.z()});
                    bits += v.bitWeight();
                }
                distinctTypeCount = typesInWindow.size();
                if (distinctTypeCount >= minDistinctTypes) {
                    double pathS = computePathStraightness(coords);
                    boolean onHighway = isHighwayTraversal(coords, pathS);
                    if (!onHighway || bits >= HIGHWAY_MIN_BITS_TO_ALERT) {
                        Long prevAlert = lastAlertMs.get(uuid);
                        if (prevAlert == null || (now - prevAlert) >= cooldownMs) {
                            lastAlertMs.put(uuid, now);
                            visitCount = history.size();
                            totalBits = bits;
                            straightness = pathS;
                            history.clear();
                            flagged = true;
                        }
                    }
                }
            }
        }
        if (flagged) {
            flagPlayer(player, visitCount, distinctTypeCount, windowSeconds, totalBits, straightness);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChunkUnload(ChunkUnloadEvent event) {
        Map<Long, List<StructureId>> worldCache = chunkCache.get(event.getWorld().getUID());
        if (worldCache == null) return;
        worldCache.remove(packChunkKey(event.getChunk().getX(), event.getChunk().getZ()));
    }

    private static <T> void evictQuarter(Set<T> set, int count) {
        Iterator<T> it = set.iterator();
        int removed = 0;
        while (removed < count && it.hasNext()) {
            it.next();
            it.remove();
            removed++;
        }
    }

    private static boolean isHoldingMaterial(Player player, Material mat) {
        PlayerInventory inv = player.getInventory();
        ItemStack main = inv.getItemInMainHand();
        ItemStack off = inv.getItemInOffHand();
        return (main != null && main.getType() == mat) || (off != null && off.getType() == mat);
    }

    private static boolean isHoldingMap(Player player) {
        PlayerInventory inv = player.getInventory();
        return isMapStack(inv.getItemInMainHand()) || isMapStack(inv.getItemInOffHand());
    }

    private static boolean isMapStack(ItemStack stack) {
        if (stack == null || stack.getType().isAir()) return false;
        Material type = stack.getType();
        return type == Material.FILLED_MAP || type.name().endsWith("_MAP");
    }

    /**
     * Merges variant keys (e.g. {@code shipwreck} and {@code shipwreck_beached}) into one logical
     * category so normal ocean boating does not falsely satisfy {@code min_distinct_types}.
     */
    static String canonicalStructureCategory(String structureKey) {
        if (structureKey == null) return "unknown";
        String key = structureKey.toLowerCase(Locale.ROOT);
        if (key.equals("shipwreck_beached")) return "shipwreck";
        return key;
    }

    /** Approximate SeedCrackerX structure-seed information gain (bits) per distinct structure class. */
    static int structureBitWeight(String structureKey) {
        if (structureKey == null) return 6;
        String key = structureKey.toLowerCase(Locale.ROOT);
        return switch (key) {
            case "swamp_hut", "desert_pyramid", "jungle_pyramid", "igloo",
                 "monument", "pillager_outpost", "trial_chambers", "abandoned_camp" -> 9;
            case "shipwreck", "shipwreck_beached", "mansion", "woodland_mansion", "nether_fossil" -> 8;
            default -> 6;
        };
    }

    /**
     * Computes path straightness {@code S = ||p_k - p_0|| / sum(||p_{i+1} - p_i||)} in {@code [0, 1]}.
     * Straight highway flights approach {@code 1.0}; intentional structure-hopping zigzags drop lower.
     */
    static double computePathStraightness(List<int[]> coords) {
        if (coords == null || coords.size() < 2) return 0.0;
        double totalDist = 0.0;
        for (int i = 1; i < coords.size(); i++) {
            double dx = coords.get(i)[0] - coords.get(i - 1)[0];
            double dz = coords.get(i)[1] - coords.get(i - 1)[1];
            totalDist += Math.hypot(dx, dz);
        }
        if (totalDist < 1.0) return 0.0;
        int[] first = coords.get(0);
        int[] last = coords.get(coords.size() - 1);
        double netDist = Math.hypot(last[0] - first[0], last[1] - first[1]);
        return Math.min(1.0, netDist / totalDist);
    }

    static boolean isCardinalOrDiagonalAngle(double dx, double dz) {
        if (Math.hypot(dx, dz) < 1.0) return false;
        double deg = Math.toDegrees(Math.atan2(dz, dx));
        double mod = ((deg % 45.0) + 45.0) % 45.0;
        double distToMultiple = Math.min(mod, 45.0 - mod);
        return distToMultiple <= HIGHWAY_ANGLE_TOLERANCE_DEG;
    }

    private static boolean isHighwayTraversal(List<int[]> coords, double straightness) {
        if (coords.size() < 2 || straightness < HIGHWAY_STRAIGHTNESS_THRESHOLD) return false;
        int[] first = coords.get(0);
        int[] last = coords.get(coords.size() - 1);
        return isCardinalOrDiagonalAngle(last[0] - first[0], last[1] - first[1]);
    }

    private static long packChunkKey(int chunkX, int chunkZ) {
        return (((long) chunkX) << 32) ^ (chunkZ & 0xFFFFFFFFL);
    }

    private void flagPlayer(Player player, int visits, int distinctTypes, int windowSeconds,
                            int totalBits, double straightness) {
        String summary = String.format(Locale.ROOT,
                "%s visited %d structures across %d types in %ds (bits~%d, straightness=%.2f)",
                player.getName(), visits, distinctTypes, windowSeconds, totalBits, straightness);
        plugin.getLogger().warning("[AntiSeedCracker] Structure recon alert: " + summary
                + " (alert-only; no automatic action taken).");

        plugin.broadcastAlert("Structure recon: " + summary);

        DatabaseManager db = plugin.getDatabaseManager();
        if (db != null && plugin.getPluginConfig().isDatabaseLogEvents()) {
            db.logEvent(DatabaseManager.EventType.STRUCTURE_RECON_FLAGGED,
                    player.getUniqueId().toString(), player.getName(), player.getWorld().getName(), summary);
        }
    }

    public void removePlayer(UUID uuid) {
        visitedStructures.remove(uuid);
        visitHistory.remove(uuid);
        lastAlertMs.remove(uuid);
        teleportGraceEnd.remove(uuid);
    }

    public void forgetWorld(UUID worldUid) {
        chunkCache.remove(worldUid);
        for (Set<StructureId> visited : visitedStructures.values()) {
            visited.removeIf(id -> worldUid.equals(id.worldUid()));
        }
    }

    public void unregister() {
        HandlerList.unregisterAll(this);
    }
}
