package me.sunsetrqsv.antiseedcracker.listeners;

import com.destroystokyo.paper.event.server.AsyncTabCompleteEvent;
import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;
import me.sunsetrqsv.antiseedcracker.database.DatabaseManager;
import me.sunsetrqsv.antiseedcracker.util.CommandUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerCommandSendEvent;
import org.bukkit.event.server.RemoteServerCommandEvent;
import org.bukkit.event.server.ServerCommandEvent;
import org.bukkit.event.server.TabCompleteEvent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

public final class CommandProtectionListener implements Listener {

    private static final String PERM_BYPASS_SEED = "antiseedcracker.bypass.seed";
    private static final String PERM_ADMIN_STATUS = "antiseedcracker.admin.status";
    private static final Pattern   MULTI_SPACE = Pattern.compile("\\s+");
    private static final Component VANILLA_UNKNOWN_COMMAND =
            Component.translatable("command.unknown.command", NamedTextColor.RED);

    private final AntiSeedCrackerPlugin plugin;
    private final Map<UUID, Deque<Long>> probingTimestamps = new ConcurrentHashMap<>();

    public CommandProtectionListener(AntiSeedCrackerPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onPlayerCommand(PlayerCommandPreprocessEvent event) {
        Player player = event.getPlayer();
        if (player.hasPermission(PERM_BYPASS_SEED)) return;

        String raw = event.getMessage().trim();
        if (!isBlocked(raw)) return;

        event.setCancelled(true);
        var cfg = plugin.getPluginConfig();
        if (cfg.isStealthMode()) {
            player.sendMessage(VANILLA_UNKNOWN_COMMAND);
        } else {
            player.sendMessage(cfg.getMessageSeedBlockedPlayer());
        }
        plugin.getLogger().warning(
                "[AntiSeedCracker] Seed command blocked for " + player.getName() + ": " + raw);

        DatabaseManager db = plugin.getDatabaseManager();
        if (db != null && cfg.isDatabaseLogEvents()) {
            db.logEvent(DatabaseManager.EventType.SEED_COMMAND_BLOCKED,
                    player.getUniqueId().toString(), player.getName(), player.getWorld().getName(), raw);
        }

        recordProbingAttempt(player);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onServerCommand(ServerCommandEvent event) {
        // RemoteServerCommandEvent extends ServerCommandEvent; handle RCON in onRemoteServerCommand.
        if (event instanceof RemoteServerCommandEvent) return;
        if (!plugin.getPluginConfig().isBlockConsoleSeed()) return;

        String raw = event.getCommand().trim();
        if (!isBlocked(raw)) return;

        event.setCancelled(true);
        event.getSender().sendMessage(plugin.getPluginConfig().getMessageSeedBlockedConsole());
        plugin.getLogger().warning("[AntiSeedCracker] Console seed command blocked: " + raw);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onRemoteServerCommand(RemoteServerCommandEvent event) {
        if (!plugin.getPluginConfig().isBlockRconSeed()) return;

        String raw = event.getCommand().trim();
        if (!isBlocked(raw)) return;

        event.setCancelled(true);
        event.getSender().sendMessage(plugin.getPluginConfig().getMessageSeedBlockedConsole());
        plugin.getLogger().warning("[AntiSeedCracker] RCON seed command blocked: " + raw);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onCommandSend(PlayerCommandSendEvent event) {
        Player player = event.getPlayer();
        var cfg = plugin.getPluginConfig();
        boolean hideAdmin = cfg.isStealthMode() && !player.hasPermission(PERM_ADMIN_STATUS);
        boolean hideSeed = !player.hasPermission(PERM_BYPASS_SEED);
        if (!hideAdmin && !hideSeed) return;

        List<String> extra = cfg.getExtraBlockedCommands();
        event.getCommands().removeIf(cmd ->
                (hideSeed && isBlockedLabel(cmd, extra))
                        || (hideAdmin && isAdminCommandLabel(cmd)));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onAsyncTabComplete(AsyncTabCompleteEvent event) {
        if (!event.isCommand()) return;
        if (!(event.getSender() instanceof Player player)) return;

        var cfg = plugin.getPluginConfig();
        boolean hideAdmin = cfg.isStealthMode() && !player.hasPermission(PERM_ADMIN_STATUS);
        boolean hideSeed = !player.hasPermission(PERM_BYPASS_SEED);
        if (!hideAdmin && !hideSeed) return;

        String buffer = event.getBuffer();
        if (buffer != null && !buffer.isBlank()) {
            String trimmed = buffer.trim();
            int firstSpace = trimmed.indexOf(' ');
            String rootToken = firstSpace >= 0 ? trimmed.substring(0, firstSpace) : trimmed;
            List<String> extra = cfg.getExtraBlockedCommands();
            if ((hideSeed && (isBlockedLabel(rootToken, extra) || isBlocked(trimmed)))
                    || (hideAdmin && isAdminCommandLabel(rootToken))) {
                event.setCompletions(List.of());
                event.setHandled(true);
                return;
            }
        }

        String prefix = buffer != null ? buffer.trim() : "";
        List<String> extra = cfg.getExtraBlockedCommands();
        java.util.function.Predicate<AsyncTabCompleteEvent.Completion> shouldHide = c -> {
            String suggestion = c.suggestion();
            return (hideSeed && (isBlockedLabel(suggestion, extra)
                    || (!prefix.isEmpty() && isBlocked(prefix + " " + suggestion))))
                    || (hideAdmin && isAdminCommandLabel(suggestion));
        };
        try {
            event.completions().removeIf(shouldHide);
        } catch (UnsupportedOperationException ignored) {
            List<AsyncTabCompleteEvent.Completion> filtered = new ArrayList<>(event.completions());
            filtered.removeIf(shouldHide);
            event.completions(filtered);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTabComplete(TabCompleteEvent event) {
        if (!(event.getSender() instanceof Player player)) return;
        var cfg = plugin.getPluginConfig();
        boolean hideAdmin = cfg.isStealthMode() && !player.hasPermission(PERM_ADMIN_STATUS);
        boolean hideSeed = !player.hasPermission(PERM_BYPASS_SEED);
        if (!hideAdmin && !hideSeed) return;

        List<String> extra = cfg.getExtraBlockedCommands();
        String buffer = event.getBuffer();
        if (buffer != null && !buffer.isBlank()) {
            String trimmed = buffer.trim();
            int firstSpace = trimmed.indexOf(' ');
            String rootToken = firstSpace >= 0 ? trimmed.substring(0, firstSpace) : trimmed;
            if ((hideSeed && (isBlockedLabel(rootToken, extra) || isBlocked(trimmed)))
                    || (hideAdmin && isAdminCommandLabel(rootToken))) {
                event.setCompletions(List.of());
                return;
            }
        }

        String prefix = buffer != null ? buffer.trim() : "";
        java.util.function.Predicate<String> shouldHide = c ->
                (hideSeed && (isBlockedLabel(c, extra)
                        || (!prefix.isEmpty() && isBlocked(prefix + " " + c))))
                        || (hideAdmin && isAdminCommandLabel(c));
        try {
            event.getCompletions().removeIf(shouldHide);
        } catch (UnsupportedOperationException ignored) {
            List<String> filtered = new ArrayList<>(event.getCompletions());
            filtered.removeIf(shouldHide);
            event.setCompletions(filtered);
        }
    }

    private static boolean isAdminCommandLabel(String label) {
        String lower = label.toLowerCase(Locale.ROOT);
        if (lower.startsWith("/")) lower = lower.substring(1);
        int colon = lower.indexOf(':');
        if (colon >= 0) lower = lower.substring(colon + 1);
        return lower.equals("asc") || lower.equals("antiseedcracker");
    }

    private static boolean isBlockedLabel(String label, List<String> extra) {
        String lower = label.toLowerCase(Locale.ROOT);
        if (lower.startsWith("/")) lower = lower.substring(1);
        int colon = lower.indexOf(':');
        if (colon >= 0) lower = lower.substring(colon + 1);
        return lower.equals("seed")
                || lower.equals("getseed")
                || lower.equals("worldseed")
                || extra.contains(lower);
    }

    boolean isBlocked(String raw) {
        String normalized = CommandUtil.normalizeRoot(raw);
        if (isSeedCommandRoot(normalized) || isExtraBlockedCommand(normalized)) return true;

        if (CommandUtil.isWrapperCommand(normalized)) {
            String effective = CommandUtil.resolveExecuteTarget(normalized);
            if (CommandUtil.DEPTH_EXCEEDED_SENTINEL.equals(effective)) return true;
            if (effective != null) {
                return isSeedCommandRoot(effective) || isExtraBlockedCommand(effective);
            }
        }
        return false;
    }

    private static boolean isSeedCommandRoot(String normalized) {
        return CommandUtil.startsWithWord(normalized, "seed")
                || CommandUtil.startsWithWord(normalized, "getseed")
                || CommandUtil.startsWithWord(normalized, "worldseed");
    }

    private boolean isExtraBlockedCommand(String normalized) {
        String collapsed = MULTI_SPACE.matcher(normalized).replaceAll(" ");
        for (String entry : plugin.getPluginConfig().getExtraBlockedCommands()) {
            if (CommandUtil.startsWithWord(collapsed, entry)) return true;
        }
        return false;
    }

    private void recordProbingAttempt(Player player) {
        var cfg = plugin.getPluginConfig();
        if (!cfg.isCommandProbingMonitorEnabled()) return;

        int  windowSeconds = cfg.getCommandProbingWindowSeconds();
        int  threshold     = cfg.getCommandProbingThreshold();
        long now           = System.currentTimeMillis();
        long windowStart   = now - (windowSeconds * 1000L);

        Deque<Long> timestamps = probingTimestamps.computeIfAbsent(
                player.getUniqueId(), k -> new ArrayDeque<>());
        boolean flagged;
        synchronized (timestamps) {
            timestamps.addLast(now);
            while (!timestamps.isEmpty() && timestamps.peekFirst() < windowStart) {
                timestamps.pollFirst();
            }
            flagged = timestamps.size() >= threshold;
            if (flagged) timestamps.clear();
        }
        if (!flagged) return;

        String summary = player.getName() + " triggered " + threshold
                + "+ blocked seed commands within " + windowSeconds + "s";
        plugin.getLogger().warning("[AntiSeedCracker] Command-probing alert: " + summary + ".");
        plugin.broadcastAlert("Command probing: " + summary);

        DatabaseManager db = plugin.getDatabaseManager();
        if (db != null && cfg.isDatabaseLogEvents()) {
            db.logEvent(DatabaseManager.EventType.COMMAND_PROBING_FLAGGED,
                    player.getUniqueId().toString(), player.getName(), player.getWorld().getName(), summary);
        }
    }

    public void removePlayer(UUID uuid) {
        probingTimestamps.remove(uuid);
    }

    public void unregister() {
        HandlerList.unregisterAll(this);
    }
}
