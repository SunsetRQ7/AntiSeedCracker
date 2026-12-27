package me.sunsetrqsv.antiseedcracker.listeners;

import com.destroystokyo.paper.event.player.PlayerPostRespawnEvent;
import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;
import me.sunsetrqsv.antiseedcracker.database.DatabaseManager;
import me.sunsetrqsv.antiseedcracker.util.CommandUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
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
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.world.WorldUnloadEvent;

import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

public final class PlayerSessionListener implements Listener {

    /**
     * Matches /locate, /locatebiome, /minecraft:locate, and all modern subcommands
     * (structure, biome, poi) including tag syntax (#minecraft:village) and namespaced IDs.
     */
    static final Pattern LOCATE_PATTERN =
            Pattern.compile("^/?(?:minecraft:)?locate(?:biome)?(?:\\s+(?:structure|biome|poi))?(?:\\s+[#\\w:/.-]+)?\\s*$",
                    Pattern.CASE_INSENSITIVE);

    private final AntiSeedCrackerPlugin plugin;

    public PlayerSessionListener(AntiSeedCrackerPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {
        initPlayer(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerTeleport(PlayerTeleportEvent event) {
        syncCachedPosition(event.getPlayer(), event.getTo());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerPostRespawn(PlayerPostRespawnEvent event) {
        syncCachedPosition(event.getPlayer(), event.getRespawnedLocation());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerChangedWorld(PlayerChangedWorldEvent event) {
        syncCachedPosition(event.getPlayer(), event.getPlayer().getLocation());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerMove(PlayerMoveEvent event) {
        if (!event.hasChangedBlock()) return;
        Location from = event.getFrom();
        Location to = event.getTo();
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

        if (!plugin.getSeedManager().hasFakeStronghold(player.getUniqueId())) {
            plugin.getSeedManager().assignFakeStronghold(
                    player,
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

        event.setCancelled(true);

        String structureArg = extractStructureArg(locateCommand);
        int[] fakeCoords = buildFakeLocateCoords(player, structureArg);
        int fakeX = fakeCoords[0];
        int fakeZ = fakeCoords[1];

        double dx = fakeX - player.getLocation().getX();
        double dz = fakeZ - player.getLocation().getZ();
        int dist = (int) Math.sqrt(dx * dx + dz * dz);

        String displayName = formatStructureName(structureArg);
        player.sendMessage(
                Component.text("The nearest " + displayName + " is at ", NamedTextColor.WHITE)
                        .append(Component.text("[" + fakeX + ", ~, " + fakeZ + "]", NamedTextColor.GREEN))
                        .append(Component.text(" (approximately ", NamedTextColor.WHITE))
                        .append(Component.text(String.valueOf(dist), NamedTextColor.GREEN))
                        .append(Component.text(" blocks away)", NamedTextColor.WHITE)));

        DatabaseManager db = plugin.getDatabaseManager();
        if (db != null && plugin.getPluginConfig().isDatabaseLogEvents()) {
            db.logEvent(DatabaseManager.EventType.LOCATE_SPOOFED,
                    player.getUniqueId().toString(),
                    player.getName(),
                    player.getWorld().getName(),
                    "Spoofed " + structureArg + " -> [" + fakeX + ", " + fakeZ + "]");
        }
    }

    static String resolveLocateCommand(String normalized) {
        if (LOCATE_PATTERN.matcher("/" + normalized).matches()) {
            return normalized;
        }
        if (CommandUtil.isWrapperCommand(normalized)) {
            String effective = CommandUtil.resolveExecuteTarget(normalized);
            if (CommandUtil.DEPTH_EXCEEDED_SENTINEL.equals(effective)) {
                // Fail-closed: deeply nested /execute chains cannot bypass /locate spoofing.
                return "locate structure minecraft:stronghold";
            }
            if (effective != null && LOCATE_PATTERN.matcher("/" + effective).matches()) {
                return effective;
            }
        }
        return null;
    }

    static String extractStructureArg(String command) {
        String[] tokens = command.replaceFirst("^/", "").split("\\s+");
        int startIdx = 1;
        if (tokens.length > startIdx) {
            String t1 = tokens[startIdx].toLowerCase(Locale.ROOT);
            if (t1.equals("structure") || t1.equals("biome") || t1.equals("poi")) {
                startIdx = 2;
            }
        }
        if (tokens.length > startIdx) return tokens[startIdx].toLowerCase(Locale.ROOT);
        return "minecraft:stronghold";
    }

    private int[] buildFakeLocateCoords(Player player, String structureArg) {
        String key = structureArg.replace("#", "");
        if (key.contains(":")) {
            key = key.substring(key.indexOf(':') + 1);
        }

        if (key.equals("stronghold") || key.equals("eye_of_ender_located")) {
            int[] fakeStronghold = plugin.getSeedManager().getFakeStronghold(player.getUniqueId());
            if (fakeStronghold != null) return fakeStronghold;
        }
        int maxOffset = plugin.getPluginConfig().getSpoofLocateMaxOffset();
        int minOffset = maxOffset / 4;
        return plugin.getSeedManager()
                .getOrAssignFakeStructureLocation(player, key, minOffset, maxOffset);
    }

    private static String formatStructureName(String id) {
        String clean = id.replace("#", "");
        String name = clean.contains(":") ? clean.substring(clean.indexOf(':') + 1) : clean;
        String[] parts = name.split("[_/-]");
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (!part.isEmpty()) {
                if (!sb.isEmpty()) sb.append(' ');
                sb.append(Character.toUpperCase(part.charAt(0)));
                sb.append(part.substring(1).toLowerCase(Locale.ROOT));
            }
        }
        return sb.toString();
    }

    public void unregister() {
        HandlerList.unregisterAll(this);
    }
}
