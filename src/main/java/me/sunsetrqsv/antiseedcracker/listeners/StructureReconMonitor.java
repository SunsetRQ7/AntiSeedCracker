package me.sunsetrqsv.antiseedcracker.listeners;

import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;
import me.sunsetrqsv.antiseedcracker.database.DatabaseManager;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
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
import org.bukkit.util.BoundingBox;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class StructureReconMonitor implements Listener {

    private static final int MAX_VISITED_PER_PLAYER      = 512;
    private static final int MAX_CACHED_CHUNKS_PER_WORLD = 16_384;

    private record StructureId(UUID worldUid, String structureKey, int minX, int minZ) {}
    private record TimedVisit(long timestampMs, String structureKey) {}

    private final AntiSeedCrackerPlugin plugin;
    private final Set<Structure> trackedStructures;

    private final Map<UUID, Set<StructureId>>             visitedStructures = new ConcurrentHashMap<>();
    private final Map<UUID, Deque<TimedVisit>>            visitHistory      = new ConcurrentHashMap<>();
    private final Map<UUID, Long>                         lastAlertMs       = new ConcurrentHashMap<>();
    private final Map<UUID, Long>                         teleportGraceEnd  = new ConcurrentHashMap<>();
    private final Map<UUID, Map<Long, List<StructureId>>> chunkCache        = new ConcurrentHashMap<>();

    public StructureReconMonitor(AntiSeedCrackerPlugin plugin) {
        this.plugin = plugin;
        this.trackedStructures = resolveTrackedStructures(
                plugin, plugin.getPluginConfig().getStructureReconTrackedStructures());
    }

    private static Set<Structure> resolveTrackedStructures(AntiSeedCrackerPlugin plugin, List<String> names) {
        Set<Structure> set = new HashSet<>();
        for (String name : names) {
            String key = name.trim().toLowerCase(Locale.ROOT);
            if (key.isEmpty()) continue;
            if (key.contains(":")) key = key.substring(key.indexOf(':') + 1);
            Structure structure = Registry.STRUCTURE.get(NamespacedKey.minecraft(key));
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
                || cause == TeleportCause.COMMAND
                || cause == TeleportCause.PLUGIN) {
            teleportGraceEnd.put(event.getPlayer().getUniqueId(),
                    System.currentTimeMillis() + (graceSec * 1000L));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        var cfg = plugin.getPluginConfig();
        if (!cfg.isStructureReconMonitorEnabled()) return;

        int fromChunkX = event.getFrom().getBlockX() >> 4;
        int fromChunkZ = event.getFrom().getBlockZ() >> 4;
        int toChunkX   = event.getTo().getBlockX() >> 4;
        int toChunkZ   = event.getTo().getBlockZ() >> 4;
        if (fromChunkX == toChunkX && fromChunkZ == toChunkZ) return;

        Player player = event.getPlayer();
        if (player.hasPermission("antiseedcracker.bypass.recon")) return;
        if (cfg.isStructureReconIgnoreCreativeAndSpectator()) {
            GameMode gm = player.getGameMode();
            if (gm == GameMode.CREATIVE || gm == GameMode.SPECTATOR) return;
        }

        UUID uuid = player.getUniqueId();
        Long graceUntil = teleportGraceEnd.get(uuid);
        if (graceUntil != null && System.currentTimeMillis() < graceUntil) return;

        World toWorld = event.getTo().getWorld();
        if (toWorld == null) return;
        UUID worldUid = toWorld.getUID();
        long chunkKey = packChunkKey(toChunkX, toChunkZ);

        Map<Long, List<StructureId>> worldCache = chunkCache.computeIfAbsent(
                worldUid, k -> new ConcurrentHashMap<>());
        List<StructureId> found = worldCache.get(chunkKey);
        if (found == null) {
            if (!toWorld.isChunkLoaded(toChunkX, toChunkZ)) return;
            Chunk chunk = event.getTo().getChunk();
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
                    NamespacedKey regKey = Registry.STRUCTURE.getKey(s.getStructure());
                    String key = regKey != null ? regKey.getKey() : s.getStructure().toString();
                    matches.add(new StructureId(
                            worldUid, key,
                            (int) Math.floor(bb.getMinX()),
                            (int) Math.floor(bb.getMinZ())));
                }
            }
            found = matches.isEmpty() ? List.of() : List.copyOf(matches);
            if (worldCache.size() >= MAX_CACHED_CHUNKS_PER_WORLD) {
                worldCache.clear();
            }
            worldCache.put(chunkKey, found);
        }
        if (found.isEmpty()) return;

        Set<StructureId> visited = visitedStructures.computeIfAbsent(
                uuid, k -> ConcurrentHashMap.newKeySet());
        if (visited.size() >= MAX_VISITED_PER_PLAYER) {
            visited.clear();
        }

        List<String> newlyVisitedTypes = new ArrayList<>();
        for (StructureId id : found) {
            if (visited.add(id)) {
                newlyVisitedTypes.add(id.structureKey());
            }
        }
        if (newlyVisitedTypes.isEmpty()) return;

        int  windowSeconds    = cfg.getStructureReconWindowSeconds();
        int  threshold        = cfg.getStructureReconThreshold();
        int  minDistinctTypes = cfg.getStructureReconMinDistinctTypes();
        long cooldownMs       = cfg.getStructureReconAlertCooldownSeconds() * 1000L;
        long now              = System.currentTimeMillis();
        long windowStart      = now - (windowSeconds * 1000L);

        Deque<TimedVisit> history = visitHistory.computeIfAbsent(uuid, k -> new ArrayDeque<>());
        boolean flagged = false;
        int distinctTypeCount = 0;

        synchronized (history) {
            for (String typeKey : newlyVisitedTypes) {
                history.addLast(new TimedVisit(now, typeKey));
            }
            while (!history.isEmpty() && history.peekFirst().timestampMs() < windowStart) {
                history.pollFirst();
            }
            if (history.size() >= threshold) {
                Set<String> typesInWindow = new HashSet<>();
                for (TimedVisit v : history) {
                    typesInWindow.add(v.structureKey());
                }
                distinctTypeCount = typesInWindow.size();
                if (distinctTypeCount >= minDistinctTypes) {
                    Long prevAlert = lastAlertMs.get(uuid);
                    if (prevAlert == null || (now - prevAlert) >= cooldownMs) {
                        lastAlertMs.put(uuid, now);
                        history.clear();
                        flagged = true;
                    }
                }
            }
        }
        if (flagged) {
            flagPlayer(player, threshold, distinctTypeCount, windowSeconds);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChunkUnload(ChunkUnloadEvent event) {
        Map<Long, List<StructureId>> worldCache = chunkCache.get(event.getWorld().getUID());
        if (worldCache == null) return;
        worldCache.remove(packChunkKey(event.getChunk().getX(), event.getChunk().getZ()));
    }

    private static long packChunkKey(int chunkX, int chunkZ) {
        return (((long) chunkX) << 32) ^ (chunkZ & 0xFFFFFFFFL);
    }

    private void flagPlayer(Player player, int threshold, int distinctTypes, int windowSeconds) {
        String summary = player.getName() + " visited " + threshold + "+ structures across "
                + distinctTypes + " distinct types within " + windowSeconds + "s";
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
    }

    public void unregister() {
        HandlerList.unregisterAll(this);
    }
}
