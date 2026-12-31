package me.sunsetrqsv.antiseedcracker.listeners;

import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;
import me.sunsetrqsv.antiseedcracker.api.event.ReconAlertEvent;
import me.sunsetrqsv.antiseedcracker.database.DatabaseManager;
import me.sunsetrqsv.antiseedcracker.math.QuantumKinematics;
import me.sunsetrqsv.antiseedcracker.util.PaperCompatBridge;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.event.vehicle.VehicleMoveEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.generator.structure.GeneratedStructure;
import org.bukkit.generator.structure.Structure;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.util.BoundingBox;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Passive, strictly alert-only <b>Recon Intelligence 2.0</b> monitor with zero gameplay friction.
 *
 * <p>Evaluates sliding-window structure visits using an explainable four-factor mathematical model:
 * <ul>
 *   <li><b>Information Gain ({@code G_info}, 40%)</b>: Dual SeedCrackerX liftable ({@code B_lift/40})
 *       and regular ({@code B_reg/32}) bit accumulators plus raw Shannon placement entropy.</li>
 *   <li><b>Canonical Diversity ({@code D_norm}, 25%)</b>: Distinct canonical structure classes
 *       (collapsing biome variants like {@code village_*} and {@code shipwreck_beached}).</li>
 *   <li><b>Non-Highway Kinematics ({@code K_kin}, 20%)</b>: Combines inverse path straightness
 *       {@code (1 - S)} and rotation-invariant circular heading entropy {@code H_tilde} centered on
 *       the player's mean resultant heading so straight Elytra/boat highways score near {@code 0}.</li>
 *   <li><b>Temporal Discovery Rate ({@code Phi_lambda}, 15%)</b>: Structures discovered per minute.</li>
 * </ul>
 *
 * <p>Stores zero Bukkit entity/world references in telemetry maps and caps offline inspection
 * snapshots to {@value #MAX_OFFLINE_SNAPSHOTS} entries ({@value #OFFLINE_SNAPSHOT_TTL_MS} ms TTL),
 * making {@code /asc inspect <player>} 100% Folia cross-region safe and immune to OOM.
 */
public final class StructureReconMonitor implements Listener {

    public enum ReconTier {
        NORMAL,
        ELEVATED,
        SUSPICIOUS
    }

    public record VisitSample(
            long timestampMs,
            String canonicalType,
            int x,
            int z,
            double liftableBits,
            double regularBits,
            double shannonBits
    ) {}

    public record ReconEvaluation(
            ReconTier tier,
            double score,
            int visitCount,
            int distinctTypes,
            List<String> canonicalTypes,
            double liftableBits,
            double regularBits,
            double shannonBits,
            double infoGainComponent,
            double diversityComponent,
            double kinematicsComponent,
            double temporalComponent,
            double straightness,
            double headingEntropyNormalized,
            double kinematicsFactor,
            double ratePerMin,
            int navDiscounts,
            int teleportGraces
    ) {}

    public enum ConfidenceBand {
        LOW,
        MEDIUM,
        HIGH,
        CRITICAL
    }

    public record QuantumPhysicsProfile(
            double renyiH2Normalized,
            double qjsdTopology,
            double schnakenbergSigmaStep,
            double taMsdAlpha,
            double vacfLag1,
            double circularRBar,
            double rayleighPValue,
            int structureInteractions,
            boolean touchAndGoSignature,
            ConfidenceBand confidenceBand,
            String narrative,
            String recommendedAction
    ) {}

    public record PlayerInspectSnapshot(
            UUID playerId,
            String playerName,
            long capturedAtMs,
            int totalAlerts,
            boolean online,
            ReconEvaluation evaluation,
            QuantumPhysicsProfile quantumProfile
    ) {
        public PlayerInspectSnapshot(UUID playerId, String playerName, long capturedAtMs,
                                     int totalAlerts, boolean online, ReconEvaluation evaluation) {
            this(playerId, playerName, capturedAtMs, totalAlerts, online, evaluation,
                    evaluateQuantumPhysics(List.of(), evaluation, 0));
        }
    }

    private static final int  MAX_VISITED_PER_PLAYER       = 512;
    private static final int  MAX_HISTORY_PER_PLAYER       = 64;
    private static final int  MAX_CACHED_CHUNKS_PER_WORLD  = 16_384;
    private static final int  MAX_OFFLINE_SNAPSHOTS        = 128;
    private static final int  MAX_TRACKED_PLAYERS          = 512;
    private static final int  MAX_MAP_DISCOUNTED_VISITS    = 3;
    private static final long OFFLINE_SNAPSHOT_TTL_MS      = 15L * 60L * 1000L;
    private static final int  NETHER_ROOF_Y                = 128;
    private static final double MAX_CONTINUOUS_STEP_BLOCKS = 128.0;

    private record StructureId(UUID worldUid, String structureKey, int minX, int minZ) {}

    private final AntiSeedCrackerPlugin plugin;
    private final Registry<Structure> structureRegistry;
    private final Set<Structure> trackedStructures;

    private final Map<UUID, Set<StructureId>>             visitedStructures = new ConcurrentHashMap<>();
    private final Map<UUID, Deque<VisitSample>>           visitHistory      = new ConcurrentHashMap<>();
    private final Map<UUID, Long>                         lastAlertMs       = new ConcurrentHashMap<>();
    private final Map<UUID, Long>                         teleportGraceEnd  = new ConcurrentHashMap<>();
    private final Map<UUID, Long>                         kinematicsGraceEnd = new ConcurrentHashMap<>();
    private final Map<UUID, Long>                         lastSeenMs        = new ConcurrentHashMap<>();
    private final Map<UUID, AtomicInteger>                mapDiscountCounts = new ConcurrentHashMap<>();
    private final Map<UUID, AtomicInteger>                navDiscountCounts = new ConcurrentHashMap<>();
    private final Map<UUID, AtomicInteger>                tpGraceCounts     = new ConcurrentHashMap<>();
    private final Map<UUID, AtomicInteger>                alertCounts       = new ConcurrentHashMap<>();
    private final Map<UUID, AtomicInteger>                interactionCounts = new ConcurrentHashMap<>();
    private final Map<UUID, PlayerInspectSnapshot>        latestSnapshots   = new ConcurrentHashMap<>();
    private final Map<UUID, Map<Long, List<StructureId>>> chunkCache        = new ConcurrentHashMap<>();

    public StructureReconMonitor(AntiSeedCrackerPlugin plugin) {
        this.plugin = plugin;
        this.structureRegistry = PaperCompatBridge.getStructureRegistry();
        this.trackedStructures = resolveTrackedStructures(
                plugin, structureRegistry, plugin.getPluginConfig().getStructureReconTrackedStructures());
    }

    private static Set<Structure> resolveTrackedStructures(
            AntiSeedCrackerPlugin plugin, Registry<Structure> registry, List<String> names) {
        Set<Structure> set = new HashSet<>();
        for (String name : names) {
            String raw = name.trim().toLowerCase(Locale.ROOT);
            if (raw.isEmpty()) continue;
            boolean explicitTag = raw.startsWith("#");
            String keyStr = explicitTag ? raw.substring(1) : raw;
            if (keyStr.isEmpty()) continue;

            NamespacedKey nsKey = NamespacedKey.fromString(keyStr);
            if (nsKey == null) {
                plugin.getLogger().warning("Invalid tracked structure key '" + name + "', skipping.");
                continue;
            }
            String key = nsKey.getKey();
            if (!explicitTag) {
                Structure direct = registry.get(nsKey);
                if (direct != null) {
                    set.add(direct);
                    continue;
                }
            }

            // Try structure tag resolution (e.g. #minecraft:abandoned_camp or bare abandoned_camp on MC 26.3+).
            boolean matchedAny = false;
            for (Structure resolved : PaperCompatBridge.resolveStructureTag(registry, nsKey)) {
                set.add(resolved);
                matchedAny = true;
            }

            // Fallback: prefix expansion for biome-split structure families (e.g. abandoned_camp -> abandoned_camp_*).
            if (!matchedAny && !explicitTag) {
                String prefix = key + "_";
                for (Structure candidate : registry) {
                    NamespacedKey candidateKey = registry.getKey(candidate);
                    if (candidateKey != null && candidateKey.getKey().startsWith(prefix)) {
                        set.add(candidate);
                        matchedAny = true;
                    }
                }
            }

            if (!matchedAny) {
                if (key.equals("abandoned_camp")) {
                    // Added in MC 26.3; absent on MC 26.1-26.2 by design.
                    plugin.getLogger().fine("Optional MC 26.3+ structure '" + name + "' not present on this server version, skipping.");
                } else {
                    plugin.getLogger().warning("Unknown tracked structure '" + name + "', skipping.");
                }
            }
        }
        return set;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (!plugin.getPluginConfig().isStructureReconMonitorEnabled()) return;
        int graceSec = plugin.getPluginConfig().getStructureReconTeleportGraceSeconds();
        if (graceSec <= 0) return;

        TeleportCause cause = event.getCause();
        UUID uuid = event.getPlayer().getUniqueId();
        long until = System.currentTimeMillis() + (graceSec * 1000L);
        if (cause == TeleportCause.NETHER_PORTAL
                || cause == TeleportCause.END_PORTAL
                || cause == TeleportCause.END_GATEWAY
                || cause == TeleportCause.COMMAND
                || cause == TeleportCause.PLUGIN) {
            teleportGraceEnd.put(uuid, until);
            tpGraceCounts.computeIfAbsent(uuid, k -> new AtomicInteger()).incrementAndGet();
        } else if (cause == TeleportCause.ENDER_PEARL
                || "CONSUMABLE_EFFECT".equals(cause.name())
                || "CHORUS_FRUIT".equals(cause.name())) {
            // Pearl/Chorus still records structure visits (blocks pearl-hopping bypass) while softening kinematics jump.
            kinematicsGraceEnd.put(uuid, until);
            tpGraceCounts.computeIfAbsent(uuid, k -> new AtomicInteger()).incrementAndGet();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onVehicleMove(VehicleMoveEvent event) {
        var from = event.getFrom();
        var to = event.getTo();
        if (to == null) return;
        for (var passenger : event.getVehicle().getPassengers()) {
            if (passenger instanceof Player player) {
                handlePlayerMove(player, from, to);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        handlePlayerMove(event.getPlayer(), event.getFrom(), event.getTo());
    }

    private void handlePlayerMove(Player player, org.bukkit.Location from, org.bukkit.Location to) {
        if (to == null) return;
        if (from.getBlockX() == to.getBlockX()
                && from.getBlockY() == to.getBlockY()
                && from.getBlockZ() == to.getBlockZ()) {
            return;
        }

        var cfg = plugin.getPluginConfig();
        if (!cfg.isStructureReconMonitorEnabled()) return;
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

        if (player.hasPermission("antiseedcracker.bypass.recon")) return;
        if (cfg.isStructureReconIgnoreCreativeAndSpectator()) {
            GameMode gm = player.getGameMode();
            if (gm == GameMode.CREATIVE || gm == GameMode.SPECTATOR) return;
        }

        UUID uuid = player.getUniqueId();
        long moveNow = System.currentTimeMillis();
        lastSeenMs.put(uuid, moveNow);
        Long graceUntil = teleportGraceEnd.get(uuid);
        if (graceUntil != null && moveNow < graceUntil) return;

        UUID worldUid = toWorld.getUID();
        long chunkKey = packChunkKey(toChunkX, toChunkZ);

        Map<Long, List<StructureId>> worldCache = chunkCache.computeIfAbsent(
                worldUid, k -> new ConcurrentHashMap<>());
        List<StructureId> found = worldCache.get(chunkKey);
        if (found == null) {
            if (!PaperCompatBridge.isOwnedByCurrentRegion(to)) return;
            if (!toWorld.isChunkLoaded(toChunkX, toChunkZ)) return;
            Chunk chunk = to.getChunk();
            Collection<GeneratedStructure> structures;
            try {
                structures = chunk.getStructures();
            } catch (Exception e) {
                return;
            }
            List<StructureId> matches = null;
            for (GeneratedStructure s : structures) {
                if (trackedStructures.contains(s.getStructure())) {
                    if (matches == null) matches = new ArrayList<>(2);
                    BoundingBox bb = s.getBoundingBox();
                    NamespacedKey regKey = structureRegistry.getKey(s.getStructure());
                    String key = regKey != null ? regKey.getKey() : s.getStructure().toString();
                    matches.add(new StructureId(
                            worldUid, key,
                            (int) Math.floor(bb.getMinX()),
                            (int) Math.floor(bb.getMinZ())));
                }
            }
            found = (matches == null) ? List.of() : List.copyOf(matches);
            if (worldCache.size() >= MAX_CACHED_CHUNKS_PER_WORLD) {
                evictQuarter(worldCache.keySet(), MAX_CACHED_CHUNKS_PER_WORLD / 4);
            }
            worldCache.put(chunkKey, found);
        }
        if (found.isEmpty()) return;

        boolean holdingEye = isHoldingMaterial(player, Material.ENDER_EYE);
        boolean holdingMap = isHoldingMap(player);

        Set<StructureId> visited = visitedStructures.computeIfAbsent(
                uuid, k -> ConcurrentHashMap.newKeySet());
        if (visited.size() >= MAX_VISITED_PER_PLAYER) {
            evictQuarter(visited, MAX_VISITED_PER_PLAYER / 4);
        }

        List<StructureId> newlyVisited = null;
        for (StructureId id : found) {
            if (holdingEye && "stronghold".equalsIgnoreCase(id.structureKey())) {
                navDiscountCounts.computeIfAbsent(uuid, k -> new AtomicInteger()).incrementAndGet();
                continue;
            }
            if (visited.add(id)) {
                if (newlyVisited == null) newlyVisited = new ArrayList<>(found.size());
                newlyVisited.add(id);
            }
        }
        if (newlyVisited == null) return;

        int  windowSeconds    = cfg.getStructureReconWindowSeconds();
        int  threshold        = cfg.getStructureReconThreshold();
        int  minDistinctTypes = cfg.getStructureReconMinDistinctTypes();
        long cooldownMs       = cfg.getStructureReconAlertCooldownSeconds() * 1000L;
        long now              = System.currentTimeMillis();
        long windowStart      = now - (windowSeconds * 1000L);

        Deque<VisitSample> history = visitHistory.computeIfAbsent(uuid, k -> new ArrayDeque<>());
        ReconEvaluation flaggedEval = null;

        synchronized (history) {
            for (StructureId id : newlyVisited) {
                String canonical = canonicalStructureCategory(id.structureKey());
                double mult = 1.0;
                if (holdingMap) {
                    int used = mapDiscountCounts.computeIfAbsent(uuid, k -> new AtomicInteger()).get();
                    if (used < MAX_MAP_DISCOUNTED_VISITS) {
                        mult = 0.5;
                        mapDiscountCounts.get(uuid).incrementAndGet();
                        navDiscountCounts.computeIfAbsent(uuid, k -> new AtomicInteger()).incrementAndGet();
                    }
                }
                history.addLast(new VisitSample(
                        now,
                        canonical,
                        id.minX(),
                        id.minZ(),
                        liftableBitWeight(canonical) * mult,
                        regularBitWeight(canonical) * mult,
                        shannonBitWeight(canonical) * mult
                ));
                while (history.size() > MAX_HISTORY_PER_PLAYER) {
                    history.pollFirst();
                }
            }
            while (!history.isEmpty() && history.peekFirst().timestampMs() < windowStart) {
                history.pollFirst();
            }

            int navDiscounts = readCounter(navDiscountCounts, uuid);
            int tpGraces = readCounter(tpGraceCounts, uuid);
            int interactions = readCounter(interactionCounts, uuid);
            List<VisitSample> snapshotVisits = new ArrayList<>(history);
            ReconEvaluation eval = evaluateVisits(snapshotVisits, navDiscounts, tpGraces, interactions);
            QuantumPhysicsProfile qp = evaluateQuantumPhysics(snapshotVisits, eval, interactions);

            int currentAlerts = readCounter(alertCounts, uuid);
            storeSnapshot(uuid, player.getName(), now, currentAlerts, true, eval, qp);

            boolean meetsConfigGates = eval.visitCount() >= threshold
                    && eval.distinctTypes() >= minDistinctTypes;
            if (eval.tier() == ReconTier.SUSPICIOUS && meetsConfigGates) {
                Long prevAlert = lastAlertMs.get(uuid);
                if (prevAlert == null || (now - prevAlert) >= cooldownMs) {
                    lastAlertMs.put(uuid, now);
                    int updatedAlerts = alertCounts.computeIfAbsent(uuid, k -> new AtomicInteger()).incrementAndGet();
                    storeSnapshot(uuid, player.getName(), now, updatedAlerts, true, eval, qp);
                    history.clear();
                    resetWindowCounters(uuid);
                    flaggedEval = eval;
                }
            }
        }
        if (flaggedEval != null) {
            flagPlayer(player, windowSeconds, flaggedEval);
        }
    }

    private void resetWindowCounters(UUID uuid) {
        interactionCounts.remove(uuid);
        navDiscountCounts.remove(uuid);
        mapDiscountCounts.remove(uuid);
        tpGraceCounts.remove(uuid);
    }

    /**
     * Returns true when a block break or container open occurred within 64 horizontal blocks
     * and 5 minutes of the player's most recent recorded structure visit.
     */
    public static boolean isWithinStructureInteractionRange(VisitSample lastVisit, int blockX, int blockZ, long nowMs) {
        if (lastVisit == null) return false;
        long ageMs = nowMs - lastVisit.timestampMs();
        if (ageMs < 0L || ageMs > 300_000L) return false;
        long dx = (long) blockX - (long) lastVisit.x();
        long dz = (long) blockZ - (long) lastVisit.z();
        return (dx * dx + dz * dz) <= 64L * 64L;
    }

    private void recordStructureInteractionIfNear(Player player, int blockX, int blockZ) {
        UUID uuid = player.getUniqueId();
        Deque<VisitSample> history = visitHistory.get(uuid);
        if (history == null) return;
        VisitSample lastVisit;
        synchronized (history) {
            lastVisit = history.peekLast();
        }
        if (isWithinStructureInteractionRange(lastVisit, blockX, blockZ, System.currentTimeMillis())) {
            interactionCounts.computeIfAbsent(uuid, k -> new AtomicInteger()).incrementAndGet();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (!plugin.getPluginConfig().isStructureReconMonitorEnabled()) return;
        if (!(event.getPlayer() instanceof Player player)) return;
        Location loc = player.getLocation();
        recordStructureInteractionIfNear(player, loc.getBlockX(), loc.getBlockZ());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        if (!plugin.getPluginConfig().isStructureReconMonitorEnabled()) return;
        Location loc = event.getBlock().getLocation();
        recordStructureInteractionIfNear(event.getPlayer(), loc.getBlockX(), loc.getBlockZ());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChunkUnload(ChunkUnloadEvent event) {
        Map<Long, List<StructureId>> worldCache = chunkCache.get(event.getWorld().getUID());
        if (worldCache == null) return;
        worldCache.remove(packChunkKey(event.getChunk().getX(), event.getChunk().getZ()));
    }

    /**
     * Thread-safe, zero-region-access inspection lookup for {@code /asc inspect <PlayerName>}.
     * Safe to call from any Folia region thread or console.
     */
    public PlayerInspectSnapshot inspectPlayer(UUID uuid, String fallbackName) {
        pruneExpiredSnapshots();
        if (uuid != null) {
            PlayerInspectSnapshot snap = latestSnapshots.get(uuid);
            if (snap != null) return snap;
        }
        if (fallbackName != null && !fallbackName.isBlank()) {
            for (PlayerInspectSnapshot snap : latestSnapshots.values()) {
                if (snap.playerName() != null && snap.playerName().equalsIgnoreCase(fallbackName)) {
                    return snap;
                }
            }
        }
        return null;
    }

    private void storeSnapshot(UUID uuid, String name, long now, int alerts, boolean online,
                               ReconEvaluation eval, QuantumPhysicsProfile qp) {
        if (latestSnapshots.size() >= MAX_OFFLINE_SNAPSHOTS && !latestSnapshots.containsKey(uuid)) {
            pruneExpiredSnapshots();
            if (latestSnapshots.size() >= MAX_OFFLINE_SNAPSHOTS) {
                evictOldestOfflineSnapshot();
            }
        }
        latestSnapshots.put(uuid, new PlayerInspectSnapshot(uuid, name, now, alerts, online, eval, qp));
    }

    private void pruneExpiredSnapshots() {
        long cutoff = System.currentTimeMillis() - OFFLINE_SNAPSHOT_TTL_MS;
        latestSnapshots.entrySet().removeIf(e -> !e.getValue().online() && e.getValue().capturedAtMs() < cutoff);
    }

    private void evictOldestOfflineSnapshot() {
        UUID oldestKey = null;
        long oldestTime = Long.MAX_VALUE;
        for (Map.Entry<UUID, PlayerInspectSnapshot> entry : latestSnapshots.entrySet()) {
            if (!entry.getValue().online() && entry.getValue().capturedAtMs() < oldestTime) {
                oldestTime = entry.getValue().capturedAtMs();
                oldestKey = entry.getKey();
            }
        }
        if (oldestKey != null) {
            latestSnapshots.remove(oldestKey);
        }
    }

    /**
     * Pure, deterministic Recon Intelligence 2.0 mathematical evaluator.
     * Shared by live tracking, {@code /asc verify} self-tests, and JUnit 5 verification tests.
     */
    public static ReconEvaluation evaluateVisits(List<VisitSample> visits, int navDiscounts, int teleportGraces) {
        return evaluateVisits(visits, navDiscounts, teleportGraces, 0);
    }

    public static ReconEvaluation evaluateVisits(List<VisitSample> visits, int navDiscounts, int teleportGraces, int structureInteractions) {
        if (visits == null || visits.isEmpty()) {
            return new ReconEvaluation(
                    ReconTier.NORMAL, 0.0, 0, 0, List.of(),
                    0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0,
                    0.0, 0.0, 0.0, 0.0, navDiscounts, teleportGraces
            );
        }

        int n = visits.size();
        Set<String> canonicalSet = new LinkedHashSet<>();
        List<int[]> coords = new ArrayList<>(n);
        double liftBits = 0.0;
        double regBits = 0.0;
        double shannonBits = 0.0;
        long minTs = Long.MAX_VALUE;
        long maxTs = Long.MIN_VALUE;

        for (VisitSample v : visits) {
            canonicalSet.add(v.canonicalType());
            coords.add(new int[]{v.x(), v.z()});
            liftBits += v.liftableBits();
            regBits += v.regularBits();
            shannonBits += v.shannonBits();
            if (v.timestampMs() < minTs) minTs = v.timestampMs();
            if (v.timestampMs() > maxTs) maxTs = v.timestampMs();
        }

        int d = canonicalSet.size();
        double gInfo = clamp01(Math.max(liftBits / 40.0, regBits / 32.0));
        double dNorm = clamp01((d - 1.0) / 4.0);

        double straightness = computePathStraightness(coords);
        double headingEntropyNorm = computeNormalizedHeadingEntropy(coords);
        double kKin = clamp01(0.50 * (1.0 - straightness) + 0.50 * headingEntropyNorm);

        double spanMs = Math.max(0.0, (double) maxTs - (double) minTs);
        double spanMinutes = Math.max(spanMs / 60_000.0, 1.0);
        double ratePerMin = n / spanMinutes;
        double phiLambda = clamp01((ratePerMin - 0.10) / 0.40);

        double infoComp = 40.0 * gInfo;
        double divComp  = 25.0 * dNorm;
        double kinComp  = 20.0 * kKin;
        double tmpComp  = 15.0 * phiLambda;
        double score    = infoComp + divComp + kinComp + tmpComp;

        QuantumPhysicsProfile qpInternal = evaluateQuantumPhysics(visits, null, 0);
        boolean slowStealthCracker = n >= 5 && d >= 4 && liftBits >= 36.0
                && qpInternal.renyiH2Normalized() >= 0.72
                && qpInternal.schnakenbergSigmaStep() >= 0.35
                && kKin >= 0.40;
        ReconTier tier;
        boolean highConfidenceSingleType = n >= 5 && kKin >= 0.45 && liftBits >= 40.0;
        if (score < 45.0 || n < 3 || (d <= 2 && kKin < 0.35 && !highConfidenceSingleType && !slowStealthCracker)) {
            tier = ReconTier.NORMAL;
        } else if ((score >= 70.0 && d >= 4 && (liftBits >= 32.0 || regBits >= 24.0) && kKin >= 0.45)
                || highConfidenceSingleType
                || slowStealthCracker) {
            // Active survival players opening chests / breaking blocks at every structure are looting, not doing touch-and-go seed recon.
            boolean activeSurvivalLooter = structureInteractions >= 4 && structureInteractions >= n;
            tier = activeSurvivalLooter ? ReconTier.ELEVATED : ReconTier.SUSPICIOUS;
        } else {
            tier = ReconTier.ELEVATED;
        }

        return new ReconEvaluation(
                tier, score, n, d, List.copyOf(canonicalSet),
                liftBits, regBits, shannonBits,
                infoComp, divComp, kinComp, tmpComp,
                straightness, headingEntropyNorm, kKin, ratePerMin,
                navDiscounts, teleportGraces
        );
    }

    private static int readCounter(Map<UUID, AtomicInteger> map, UUID uuid) {
        AtomicInteger counter = map.get(uuid);
        return counter != null ? counter.get() : 0;
    }

    private static double clamp01(double v) {
        if (!Double.isFinite(v)) return 0.0;
        return Math.max(0.0, Math.min(1.0, v));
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

    static boolean isExplorerMapStack(ItemStack stack) {
        if (stack == null || stack.getType().isAir()) return false;
        Material type = stack.getType();
        if (type != Material.FILLED_MAP && !type.name().endsWith("_MAP")) return false;
        // Distinct 26.3+ explorer map materials (e.g. *_EXPLORER_MAP) qualify directly.
        if (type != Material.FILLED_MAP && type.name().contains("EXPLORER")) return true;
        if (PaperCompatBridge.hasMapDecorations(stack)) {
            return true;
        }
        if (stack.hasItemMeta() && stack.getItemMeta() instanceof MapMeta meta) {
            return meta.hasDisplayName() || meta.hasLore();
        }
        return false;
    }

    private static boolean isMapStack(ItemStack stack) {
        return isExplorerMapStack(stack);
    }

    /**
     * Merges biome/variant keys (e.g. {@code village_*}, {@code shipwreck_beached},
     * {@code ocean_ruin_*}) into one logical placement set so normal exploration does not
     * falsely inflate canonical diversity.
     */
    public static String canonicalStructureCategory(String structureKey) {
        if (structureKey == null) return "unknown";
        String key = structureKey.toLowerCase(Locale.ROOT);
        int colon = key.indexOf(':');
        if (colon >= 0) key = key.substring(colon + 1);
        if (key.equals("shipwreck_beached")) return "shipwreck";
        if (key.startsWith("village_")) return "village";
        if (key.startsWith("ocean_ruin_")) return "ocean_ruin";
        if (key.startsWith("abandoned_camp_")) return "abandoned_camp";
        if (key.equals("ocean_monument")) return "monument";
        if (key.equals("jungle_temple")) return "jungle_pyramid";
        if (key.equals("woodland_mansion")) return "mansion";
        return key;
    }

    /** SeedCrackerX liftable structure-seed bit contribution (target >= 40 bits). */
    public static double liftableBitWeight(String canonicalKey) {
        if (canonicalKey == null) return 0.0;
        return switch (canonicalKey) {
            case "desert_pyramid", "igloo", "jungle_pyramid", "swamp_hut",
                 "pillager_outpost", "abandoned_camp" -> 9.0;
            case "shipwreck" -> 8.0;
            default -> 0.0;
        };
    }

    /** SeedCrackerX regular structure-seed bit contribution (target >= 32 bits). */
    public static double regularBitWeight(String canonicalKey) {
        if (canonicalKey == null) return 0.0;
        return switch (canonicalKey) {
            case "desert_pyramid", "igloo", "jungle_pyramid", "swamp_hut",
                 "monument", "abandoned_camp" -> 9.0;
            case "shipwreck" -> 8.0;
            case "end_city" -> 6.0;
            default -> 0.0;
        };
    }

    /** Exact Shannon placement entropy H(c) in bits for vanilla random_spread placement sets. */
    public static double shannonBitWeight(String canonicalKey) {
        if (canonicalKey == null) return 6.0;
        return switch (canonicalKey) {
            case "mansion" -> 11.26;
            case "village" -> 9.40;
            case "desert_pyramid", "igloo", "jungle_pyramid", "swamp_hut",
                 "pillager_outpost", "abandoned_camp" -> 9.17;
            case "monument" -> 8.95;
            case "trial_chambers" -> 8.92;
            case "shipwreck" -> 8.64;
            case "end_city" -> 5.80;
            default -> 6.00;
        };
    }

    /** Legacy helper retained for backward test compatibility. */
    static int structureBitWeight(String structureKey) {
        String c = canonicalStructureCategory(structureKey);
        return (int) Math.round(Math.max(liftableBitWeight(c), Math.max(regularBitWeight(c), 6.0)));
    }

    /**
     * Computes quantum-inspired information theory, non-equilibrium statistical physics,
     * and adversarial-psychology Touch-and-Go telemetry for a player's structure-visit window.
     */
    public static QuantumPhysicsProfile evaluateQuantumPhysics(
            List<VisitSample> visits, ReconEvaluation eval, int structureInteractions) {
        if (visits == null || visits.isEmpty()) {
            return new QuantumPhysicsProfile(
                    0.0, 0.0, 0.0, Double.NaN, 0.0, 0.0, 1.0,
                    Math.max(0, structureInteractions), false,
                    ConfidenceBand.LOW,
                    "No crackable structure telemetry recorded yet.",
                    "No action needed."
            );
        }

        int n = visits.size();
        Map<String, Integer> typeIdx = new LinkedHashMap<>();
        int[] typeCounts = new int[8];
        int[][] transitions = new int[8][8];
        double[] xs = new double[n];
        double[] zs = new double[n];

        int prevIdx = -1;
        for (int i = 0; i < n; i++) {
            VisitSample v = visits.get(i);
            xs[i] = v.x();
            zs[i] = v.z();
            int idxType = typeIdx.computeIfAbsent(v.canonicalType(), k -> Math.min(typeIdx.size(), 7));
            typeCounts[idxType]++;
            if (prevIdx >= 0) {
                transitions[prevIdx][idxType]++;
            }
            prevIdx = idxType;
        }

        int kActive = Math.max(2, typeIdx.size());
        int[] trimmedCounts = new int[kActive];
        System.arraycopy(typeCounts, 0, trimmedCounts, 0, kActive);
        int[][] trimmedTrans = new int[kActive][kActive];
        for (int i = 0; i < kActive; i++) {
            System.arraycopy(transitions[i], 0, trimmedTrans[i], 0, kActive);
        }

        double renyiH2 = QuantumKinematics.renyiCollisionEntropyNormalized(trimmedCounts);
        double qjsd = QuantumKinematics.quantumJsDivergence(trimmedTrans);
        double sigmaStep = QuantumKinematics.schnakenbergEntropyProductionPerStep(trimmedTrans, Math.max(1, n - 1));
        double alpha = QuantumKinematics.anomalousDiffusionAlpha(xs, zs, n);
        double vacf = QuantumKinematics.lag1VelocityAutocorrelation(xs, zs, n);
        double rBar = QuantumKinematics.circularMeanResultantLength(xs, zs, n);
        double rayleighP = QuantumKinematics.rayleighPValue(rBar, Math.max(0, n - 2));

        int safeInteractions = Math.max(0, structureInteractions);
        boolean touchAndGo = n >= 4 && safeInteractions == 0;

        ConfidenceBand band;
        String narrative;
        String nextAction;
        if (eval == null || eval.tier() == ReconTier.NORMAL) {
            band = ConfidenceBand.LOW;
            narrative = String.format(Locale.ROOT,
                    "Normal exploration (%d structures across %d types, %d chest/block interactions).",
                    n, typeIdx.size(), safeInteractions);
            nextAction = "No action needed — matches regular survival play.";
        } else if (eval.tier() == ReconTier.ELEVATED) {
            band = touchAndGo ? ConfidenceBand.HIGH : ConfidenceBand.MEDIUM;
            narrative = touchAndGo
                    ? String.format(Locale.ROOT,
                        "Touch-and-go scouting: passed %d structures (%d types) with 0 chest/block interactions.",
                        n, typeIdx.size())
                    : String.format(Locale.ROOT,
                        "Fast structure visits: %d structures (%d types, %d chest/block interactions, %.0f lift bits).",
                        n, typeIdx.size(), safeInteractions, eval.liftableBits());
            nextAction = "Watch passively; do not confront or tip off the player.";
        } else {
            band = (touchAndGo && renyiH2 >= 0.70) ? ConfidenceBand.CRITICAL : ConfidenceBand.HIGH;
            String routeLabel = (eval.straightness() < 0.55) ? "zigzag route" : "directed route";
            narrative = String.format(Locale.ROOT,
                    "High-likelihood seed recon: passed %d structures (%d types, %.0f lift bits) with %d chest/block interactions on a %s.",
                    n, typeIdx.size(), eval.liftableBits(), safeInteractions, routeLabel);
            nextAction = "Check /asc audit for exposed worldgen salts and monitor passively (avoid tipping off the player).";
        }

        return new QuantumPhysicsProfile(
                renyiH2, qjsd, sigmaStep, alpha, vacf, rBar, rayleighP,
                safeInteractions, touchAndGo, band, narrative, nextAction
        );
    }

    /**
     * Computes path straightness {@code S = ||p_k - p_0|| / sum(||p_{i+1} - p_i||)} in {@code [0, 1]}.
     * Straight highway flights approach {@code 1.0}; intentional structure-hopping zigzags drop lower.
     */
    public static double computePathStraightness(List<int[]> coords) {
        if (coords == null || coords.size() < 2) return 0.0;
        double totalDist = 0.0;
        for (int i = 1; i < coords.size(); i++) {
            double dx = (double) coords.get(i)[0] - coords.get(i - 1)[0];
            double dz = (double) coords.get(i)[1] - coords.get(i - 1)[1];
            totalDist += Math.hypot(dx, dz);
        }
        if (totalDist < 1.0) return 0.0;
        int[] first = coords.get(0);
        int[] last = coords.get(coords.size() - 1);
        double netDist = Math.hypot((double) last[0] - first[0], (double) last[1] - first[1]);
        return Math.min(1.0, netDist / totalDist);
    }

    /**
     * Computes rotation-invariant circular heading entropy {@code H_tilde in [0, 1]} across 8 octants
     * centered on the mean resultant heading {@code theta_bar}, eliminating cardinal bin-boundary
     * aliasing on straight highways.
     */
    public static double computeNormalizedHeadingEntropy(List<int[]> coords) {
        if (coords == null || coords.size() < 3) return 0.0;
        double sumDx = 0.0;
        double sumDz = 0.0;
        List<double[]> steps = new ArrayList<>(coords.size() - 1);
        for (int i = 1; i < coords.size(); i++) {
            double dx = (double) coords.get(i)[0] - coords.get(i - 1)[0];
            double dz = (double) coords.get(i)[1] - coords.get(i - 1)[1];
            if (Math.hypot(dx, dz) >= 1.0) {
                steps.add(new double[]{dx, dz});
                sumDx += dx;
                sumDz += dz;
            }
        }
        int k = steps.size();
        if (k < 2) return 0.0;

        double meanTheta = Math.atan2(sumDz, sumDx);
        int[] bins = new int[8];
        for (double[] step : steps) {
            double theta = Math.atan2(step[1], step[0]);
            double delta = wrapAnglePi(theta - meanTheta);
            double shifted = (delta + (Math.PI / 8.0)) % (2.0 * Math.PI);
            if (shifted < 0.0) shifted += 2.0 * Math.PI;
            int bin = (int) Math.floor(shifted / (Math.PI / 4.0)) & 7;
            bins[bin]++;
        }

        double entropy = 0.0;
        for (int count : bins) {
            if (count > 0) {
                double p = (double) count / k;
                entropy -= p * (Math.log(p) / Math.log(2.0));
            }
        }
        double maxEntropy = Math.log(Math.min(k, 8)) / Math.log(2.0);
        if (maxEntropy <= 0.0) return 0.0;
        return clamp01(entropy / maxEntropy);
    }

    private static double wrapAnglePi(double angle) {
        double a = (angle + Math.PI) % (2.0 * Math.PI);
        if (a < 0.0) a += 2.0 * Math.PI;
        return a - Math.PI;
    }

    static boolean isCardinalOrDiagonalAngle(double dx, double dz) {
        if (Math.hypot(dx, dz) < 1.0) return false;
        double deg = Math.toDegrees(Math.atan2(dz, dx));
        double mod = ((deg % 45.0) + 45.0) % 45.0;
        double distToMultiple = Math.min(mod, 45.0 - mod);
        return distToMultiple <= 5.0;
    }

    private static long packChunkKey(int chunkX, int chunkZ) {
        return (((long) chunkX) << 32) ^ (chunkZ & 0xFFFFFFFFL);
    }

    private void flagPlayer(Player player, int windowSeconds, ReconEvaluation eval) {
        ReconAlertEvent alertEvent = new ReconAlertEvent(
                player.getUniqueId(), player.getName(), player.getWorld().getName(), windowSeconds, eval);
        plugin.getServer().getPluginManager().callEvent(alertEvent);
        if (alertEvent.isCancelled()) {
            return;
        }

        String summary = String.format(Locale.ROOT,
                "%s [%s R=%.1f/100] %d visits across %d types in %ds (B_lift=%.0f B_reg=%.0f S=%.2f H=%.2f)",
                player.getName(), eval.tier().name(), eval.score(),
                eval.visitCount(), eval.distinctTypes(), windowSeconds,
                eval.liftableBits(), eval.regularBits(),
                eval.straightness(), eval.headingEntropyNormalized());
        plugin.getLogger().warning("Structure recon alert: " + summary
                + " (alert-only; run '/asc inspect " + player.getName() + "').");

        plugin.broadcastReconAlert(player.getName(), summary);

        DatabaseManager db = plugin.getDatabaseManager();
        if (db != null && plugin.getPluginConfig().isDatabaseLogEvents()) {
            db.logEvent(DatabaseManager.EventType.STRUCTURE_RECON_FLAGGED,
                    player.getUniqueId().toString(), player.getName(), player.getWorld().getName(), summary);
        }
    }

    public static PlayerInspectSnapshot markSnapshotOffline(PlayerInspectSnapshot existing, long nowMs) {
        return new PlayerInspectSnapshot(
                existing.playerId(), existing.playerName(), nowMs,
                existing.totalAlerts(), false, existing.evaluation(), existing.quantumProfile());
    }

    public void removePlayer(UUID uuid) {
        // Retain TTL-bounded visit telemetry across disconnects to defeat relog-to-reset evasion.
        long now = System.currentTimeMillis();
        teleportGraceEnd.remove(uuid);
        kinematicsGraceEnd.remove(uuid);
        lastSeenMs.put(uuid, now);
        latestSnapshots.computeIfPresent(uuid, (id, existing) -> markSnapshotOffline(existing, now));
        pruneExpiredOfflineTelemetry(now);
    }

    private void pruneExpiredOfflineTelemetry(long now) {
        long ttlMs = Math.max(OFFLINE_SNAPSHOT_TTL_MS,
                plugin.getPluginConfig().getStructureReconWindowSeconds() * 1000L);
        if (visitHistory.size() <= MAX_TRACKED_PLAYERS && lastSeenMs.size() <= MAX_TRACKED_PLAYERS) {
            lastSeenMs.entrySet().removeIf(entry -> {
                if ((now - entry.getValue()) > ttlMs) {
                    purgePlayerTelemetry(entry.getKey());
                    return true;
                }
                return false;
            });
            return;
        }
        // Hard cap eviction if tracked map exceeds MAX_TRACKED_PLAYERS.
        int toRemove = Math.max(1, visitHistory.size() - (MAX_TRACKED_PLAYERS * 3 / 4));
        Iterator<UUID> it = visitHistory.keySet().iterator();
        while (toRemove > 0 && it.hasNext()) {
            UUID victim = it.next();
            purgePlayerTelemetry(victim);
            toRemove--;
        }
    }

    private void purgePlayerTelemetry(UUID uuid) {
        visitedStructures.remove(uuid);
        visitHistory.remove(uuid);
        lastAlertMs.remove(uuid);
        teleportGraceEnd.remove(uuid);
        kinematicsGraceEnd.remove(uuid);
        navDiscountCounts.remove(uuid);
        mapDiscountCounts.remove(uuid);
        tpGraceCounts.remove(uuid);
        alertCounts.remove(uuid);
        interactionCounts.remove(uuid);
        lastSeenMs.remove(uuid);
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
