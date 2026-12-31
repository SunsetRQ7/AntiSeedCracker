package me.sunsetrqsv.antiseedcracker.listeners;

import com.destroystokyo.paper.event.player.PlayerPostRespawnEvent;
import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;
import me.sunsetrqsv.antiseedcracker.database.DatabaseManager;
import me.sunsetrqsv.antiseedcracker.scheduler.FoliaSchedulerUtil;
import me.sunsetrqsv.antiseedcracker.ui.ChatTheme;
import me.sunsetrqsv.antiseedcracker.util.CommandUtil;
import me.sunsetrqsv.antiseedcracker.util.PaperCompatBridge;
import me.sunsetrqsv.antiseedcracker.util.PlatformUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.world.WorldUnloadEvent;

import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class PlayerSessionListener implements Listener {

    /**
     * Matches /locate, /locatebiome, /minecraft:locate with a required target argument
     * (rejecting bare /locate or bare /locate structure so vanilla handles syntax errors).
     */
    static final Pattern LOCATE_PATTERN =
            Pattern.compile("^/?(?:minecraft:)?(locatebiome|locate)\\s+(?:(structure|biome|poi)\\s+)?([#a-z0-9_:/.-]+)\\s*$");

    private static final Pattern VALID_KEY_SYNTAX =
            Pattern.compile("^#?(?:[a-z0-9_.-]+:)?[a-z0-9_/.-]+$");

    public record LocateQuery(String kind, String target) {}

    private static final boolean HAS_POST_RESPAWN =
            PlatformUtil.classExists("com.destroystokyo.paper.event.player.PlayerPostRespawnEvent");

    private final AntiSeedCrackerPlugin plugin;
    private final Listener respawnBridge;

    public PlayerSessionListener(AntiSeedCrackerPlugin plugin) {
        this.plugin = plugin;
        this.respawnBridge = HAS_POST_RESPAWN ? new PaperPostRespawnBridge(this) : new BukkitRespawnBridge(this);
        plugin.getServer().getPluginManager().registerEvents(respawnBridge, plugin);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {
        initPlayer(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerTeleport(PlayerTeleportEvent event) {
        syncCachedPosition(event.getPlayer(), event.getTo());
    }

    void handlePostRespawn(Player p, Location loc) {
        if (p == null) return;
        syncCachedPosition(p, loc != null ? loc : p.getLocation());
        if (plugin.getAntiEspInterceptor() != null) {
            plugin.getAntiEspInterceptor().registerPlayerEntityId(p.getUniqueId(), p.getEntityId());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerChangedWorld(PlayerChangedWorldEvent event) {
        syncCachedPosition(event.getPlayer(), event.getPlayer().getLocation());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerMove(PlayerMoveEvent event) {
        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null) return;
        if (from.getBlockX() == to.getBlockX()
                && from.getBlockY() == to.getBlockY()
                && from.getBlockZ() == to.getBlockZ()) {
            return;
        }
        if ((from.getBlockX() >> 4) == (to.getBlockX() >> 4)
                && (from.getBlockZ() >> 4) == (to.getBlockZ() >> 4)) {
            return;
        }
        syncCachedPosition(event.getPlayer(), to);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuit(PlayerQuitEvent event) {
        cleanupPlayer(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerKick(PlayerKickEvent event) {
        cleanupPlayer(event.getPlayer().getUniqueId());
    }

    private void cleanupPlayer(UUID uuid) {
        plugin.getSeedManager().removePlayer(uuid);
        if (plugin.getEnchantmentPacketInterceptor() != null) {
            plugin.getEnchantmentPacketInterceptor().removePlayer(uuid);
        }
        if (plugin.getGlobalSoundCoordInterceptor() != null) {
            plugin.getGlobalSoundCoordInterceptor().removePlayer(uuid);
        }
        if (plugin.getAntiEspInterceptor() != null) {
            plugin.getAntiEspInterceptor().removePlayer(uuid);
        }
        if (plugin.getEnchantmentRngProtector() != null) {
            plugin.getEnchantmentRngProtector().removePlayer(uuid);
        }
        if (plugin.getStructureReconMonitor() != null) {
            plugin.getStructureReconMonitor().removePlayer(uuid);
        }
        if (plugin.getCommandProtectionListener() != null) {
            plugin.getCommandProtectionListener().removePlayer(uuid);
        }
    }

    private void syncCachedPosition(Player player, Location loc) {
        var interceptor = plugin.getGlobalSoundCoordInterceptor();
        if (interceptor != null && loc != null) {
            interceptor.updatePlayerPosition(
                    player.getUniqueId(), loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldUnload(WorldUnloadEvent event) {
        var uid = event.getWorld().getUID();
        plugin.getSeedIntegrityMonitor().forgetWorld(uid);
        if (plugin.getStructureReconMonitor() != null) {
            plugin.getStructureReconMonitor().forgetWorld(uid);
        }
        if (plugin.getEndSpikeProtector() != null) {
            plugin.getEndSpikeProtector().forgetWorld(uid);
        }
    }

    public void initPlayer(Player player) {
        plugin.getSeedManager().getOrCreateFakeSeed(player.getUniqueId());
        syncCachedPosition(player, player.getLocation());
        if (plugin.getAntiEspInterceptor() != null) {
            plugin.getAntiEspInterceptor().registerPlayerEntityId(player.getUniqueId(), player.getEntityId());
        }

        if (!plugin.getSeedManager().hasFakeStronghold(player.getUniqueId())) {
            Location loc = player.getLocation();
            var world = player.getWorld();
            plugin.getSeedManager().assignFakeStronghold(
                    player.getUniqueId(),
                    world.getUID(),
                    loc.getBlockX(),
                    loc.getBlockZ(),
                    world.getMinHeight(),
                    world.getMaxHeight(),
                    plugin.getPluginConfig().getFakeStrongholdMinDist(),
                    plugin.getPluginConfig().getFakeStrongholdMaxDist()
            );
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlayerCommand(PlayerCommandPreprocessEvent event) {
        if (!plugin.getPluginConfig().isSpoofLocateEnabled()) return;

        Player player = event.getPlayer();
        if (player.hasPermission("antiseedcracker.bypass.locate")) return;

        String raw = event.getMessage().trim();
        String normalized = CommandUtil.normalizeRoot(raw);
        String locateCommand = resolveLocateCommand(normalized);
        if (locateCommand == null) return;

        if (!player.hasPermission("minecraft.command.locate")) return;

        LocateQuery query = parseLocateQuery(locateCommand);
        if (query == null || !isValidLocateTarget(query)) {
            // Let vanilla reject incomplete or invalid /locate syntax naturally (no spoof oracle).
            return;
        }

        event.setCancelled(true);

        int[] fakeCoords = buildFakeLocateCoords(player, query.target());
        int fakeX = fakeCoords[0];
        int fakeZ = fakeCoords[1];

        double dx = fakeX - player.getLocation().getX();
        double dz = fakeZ - player.getLocation().getZ();
        int dist = (int) Math.round(Math.hypot(dx, dz));

        ChatTheme.send(player, buildVanillaLocateSuccessComponent(query, fakeX, fakeZ, dist));

        DatabaseManager db = plugin.getDatabaseManager();
        if (db != null && plugin.getPluginConfig().isDatabaseLogEvents()) {
            db.logEvent(DatabaseManager.EventType.LOCATE_SPOOFED,
                    player.getUniqueId().toString(),
                    player.getName(),
                    player.getWorld().getName(),
                    "Spoofed " + query.kind() + " " + query.target() + " -> [" + fakeX + ", " + fakeZ + "]");
        }
    }

    /**
     * Builds a vanilla-identical translatable {@code /locate} success response with clickable
     * green coordinates ({@code [x, ~, z]}) and vanilla hover tooltip.
     */
    public static Component buildVanillaLocateSuccessComponent(LocateQuery query, int fakeX, int fakeZ, int dist) {
        String translationKey = switch (query.kind()) {
            case "biome" -> "commands.locate.biome.success";
            case "poi" -> "commands.locate.poi.success";
            default -> "commands.locate.structure.success";
        };
        Component coordsComponent = Component.text("[" + fakeX + ", ~, " + fakeZ + "]", NamedTextColor.GREEN)
                .clickEvent(ClickEvent.suggestCommand("/tp @s " + fakeX + " ~ " + fakeZ))
                .hoverEvent(HoverEvent.showText(Component.translatable("chat.coordinates.tooltip")));
        return Component.translatable(
                translationKey,
                Component.text(query.target()),
                coordsComponent,
                Component.text(String.valueOf(dist))
        );
    }

    static String resolveLocateCommand(String normalized) {
        if (parseLocateQuery(normalized) != null) {
            return normalized;
        }
        if (CommandUtil.isWrapperCommand(normalized)) {
            String effective = CommandUtil.resolveExecuteTarget(normalized);
            if (CommandUtil.DEPTH_EXCEEDED_SENTINEL.equals(effective)) {
                // Fail-closed only when the chain references locate, avoiding spurious spoofs.
                String lower = normalized.toLowerCase(Locale.ROOT);
                return (lower.contains("locate")) ? "locate structure minecraft:stronghold" : null;
            }
            if (effective != null && parseLocateQuery(effective) != null) {
                return effective;
            }
        }
        return null;
    }

    /**
     * Parses a normalized {@code locate} or {@code locatebiome} command into a structured
     * {@link LocateQuery}, returning {@code null} for incomplete/bare commands (e.g. {@code /locate}
     * or {@code /locate structure}) so vanilla syntax error handling is preserved.
     */
    public static LocateQuery parseLocateQuery(String command) {
        if (command == null || command.isBlank()) return null;
        Matcher m = LOCATE_PATTERN.matcher(command.trim());
        if (!m.matches()) return null;

        String cmd = m.group(1);
        String sub = m.group(2);
        String rawTarget = m.group(3);

        // Reject bare "/locate structure", "/locate biome", "/locate poi" where the subcommand
        // itself was captured as the target.
        if (sub == null && cmd.equals("locate")
                && (rawTarget.equals("structure") || rawTarget.equals("biome") || rawTarget.equals("poi"))) {
            return null;
        }

        String kind = cmd.equals("locatebiome") ? "biome" : (sub != null ? sub : "structure");
        String normalizedTarget = normalizeNamespacedTarget(rawTarget);
        return new LocateQuery(kind, normalizedTarget);
    }

    static String extractStructureArg(String command) {
        LocateQuery q = parseLocateQuery(command);
        return q != null ? q.target() : null;
    }

    /**
     * Validates that a {@link LocateQuery} references a syntactically valid tag or a real
     * registered structure/biome (when running inside Paper/Folia) so gibberish targets like
     * {@code /locate structure asdfgh} fall through to vanilla's real error message.
     */
    public static boolean isValidLocateTarget(LocateQuery query) {
        if (query == null || query.target() == null || query.target().isBlank()) return false;
        String target = query.target();
        if (!VALID_KEY_SYNTAX.matcher(target).matches()) return false;

        try {
            if (Bukkit.getServer() == null) {
                return true;
            }
            return PaperCompatBridge.isRegisteredLocateTarget(query.kind(), target);
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static String normalizeNamespacedTarget(String raw) {
        boolean isTag = raw.startsWith("#");
        String body = isTag ? raw.substring(1) : raw;
        if (!body.contains(":")) {
            body = "minecraft:" + body;
        }
        return isTag ? "#" + body : body;
    }

    private int[] buildFakeLocateCoords(Player player, String structureArg) {
        String key = structureArg.replace("#", "");
        if (key.contains(":")) {
            key = key.substring(key.indexOf(':') + 1);
        }

        if (key.equals("stronghold") || key.equals("eye_of_ender_located")) {
            Location loc = player.getLocation();
            int[] xyz = plugin.getSeedManager().deriveDeterministicFakeStronghold(
                    player.getWorld().getUID(),
                    loc.getBlockX(),
                    loc.getBlockZ(),
                    player.getWorld().getMinHeight(),
                    player.getWorld().getMaxHeight(),
                    plugin.getPluginConfig().getFakeStrongholdMinDist(),
                    plugin.getPluginConfig().getFakeStrongholdMaxDist()
            );
            return new int[]{xyz[0], xyz[2]};
        }
        int maxOffset = plugin.getPluginConfig().getSpoofLocateMaxOffset();
        int minOffset = maxOffset / 4;
        // Preserve full namespaced key (including # tag prefix) so distinct targets never collide.
        Location loc = player.getLocation();
        return plugin.getSeedManager().deriveDeterministicFakeStructure(
                player.getWorld().getUID(), structureArg, loc.getBlockX(), loc.getBlockZ(), minOffset, maxOffset);
    }

    public void unregister() {
        HandlerList.unregisterAll(this);
        if (respawnBridge != null) {
            HandlerList.unregisterAll(respawnBridge);
        }
    }

    private static final class PaperPostRespawnBridge implements Listener {
        private final PlayerSessionListener owner;
        PaperPostRespawnBridge(PlayerSessionListener owner) { this.owner = owner; }

        @EventHandler(priority = EventPriority.MONITOR)
        public void onPlayerPostRespawn(PlayerPostRespawnEvent event) {
            owner.handlePostRespawn(event.getPlayer(), event.getRespawnedLocation());
        }
    }

    private static final class BukkitRespawnBridge implements Listener {
        private final PlayerSessionListener owner;
        BukkitRespawnBridge(PlayerSessionListener owner) { this.owner = owner; }

        @EventHandler(priority = EventPriority.MONITOR)
        public void onPlayerRespawn(PlayerRespawnEvent event) {
            Player player = event.getPlayer();
            Location loc = event.getRespawnLocation();
            FoliaSchedulerUtil.runForEntityDelayed(owner.plugin, player, () -> owner.handlePostRespawn(player, loc), 1L);
        }
    }
}
