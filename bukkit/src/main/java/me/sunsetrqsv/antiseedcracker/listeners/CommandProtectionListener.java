package me.sunsetrqsv.antiseedcracker.listeners;

import com.destroystokyo.paper.event.server.AsyncTabCompleteEvent;
import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;
import me.sunsetrqsv.antiseedcracker.database.DatabaseManager;
import me.sunsetrqsv.antiseedcracker.ui.ChatTheme;
import me.sunsetrqsv.antiseedcracker.util.CommandUtil;
import me.sunsetrqsv.antiseedcracker.util.PlatformUtil;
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

    private static final boolean HAS_ASYNC_TAB =
            PlatformUtil.classExists("com.destroystokyo.paper.event.server.AsyncTabCompleteEvent");

    private final AntiSeedCrackerPlugin plugin;
    private final Map<UUID, Deque<Long>> probingTimestamps = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastProbingAlertMs = new ConcurrentHashMap<>();
    private final Listener paperAsyncTabBridge;

    public CommandProtectionListener(AntiSeedCrackerPlugin plugin) {
        this.plugin = plugin;
        if (HAS_ASYNC_TAB) {
            this.paperAsyncTabBridge = new PaperAsyncTabBridge(this);
            plugin.getServer().getPluginManager().registerEvents(paperAsyncTabBridge, plugin);
        } else {
            this.paperAsyncTabBridge = null;
        }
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
            ChatTheme.send(player, VANILLA_UNKNOWN_COMMAND);
        } else {
            ChatTheme.send(player, ChatTheme.parseUserText(cfg.getMessageSeedBlockedPlayer()));
        }
        plugin.getLogger().warning(
                "Seed command blocked for " + player.getName() + ": " + raw);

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
        ChatTheme.send(event.getSender(), ChatTheme.parseUserText(plugin.getPluginConfig().getMessageSeedBlockedConsole()));
        plugin.getLogger().warning("Console seed command blocked: " + raw);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onRemoteServerCommand(RemoteServerCommandEvent event) {
        if (!plugin.getPluginConfig().isBlockRconSeed()) return;

        String raw = event.getCommand().trim();
        if (!isBlocked(raw)) return;

        event.setCancelled(true);
        ChatTheme.send(event.getSender(), ChatTheme.parseUserText(plugin.getPluginConfig().getMessageSeedBlockedConsole()));
        plugin.getLogger().warning("RCON seed command blocked: " + raw);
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
    public void onTabComplete(TabCompleteEvent event) {
        if (!(event.getSender() instanceof Player player)) return;
        var cfg = plugin.getPluginConfig();
        boolean hideAdmin = cfg.isStealthMode() && !player.hasPermission(PERM_ADMIN_STATUS);
        boolean hideSeed = !player.hasPermission(PERM_BYPASS_SEED);
        if (!hideAdmin && !hideSeed) return;

        List<String> extra = cfg.getExtraBlockedCommands();
        String buffer = event.getBuffer();
        String trimmed = (buffer != null) ? buffer.trim() : "";
        if (!trimmed.isEmpty()) {
            int firstSpace = CommandUtil.indexOfWhitespace(trimmed);
            String rootToken = firstSpace >= 0 ? trimmed.substring(0, firstSpace) : trimmed;
            if ((hideSeed && (isBlockedLabel(rootToken, extra) || isBlocked(trimmed)))
                    || (hideAdmin && isAdminCommandLabel(rootToken))) {
                event.setCompletions(List.of());
                return;
            }
        }

        String prefix = trimmed;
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
        String lower = CommandUtil.normalizeRoot(label);
        return lower.equals("asc") || lower.equals("antiseedcracker");
    }

    private static boolean isBlockedLabel(String label, List<String> extra) {
        String lower = CommandUtil.normalizeRoot(label);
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
        List<String> extra = plugin.getPluginConfig().getExtraBlockedCommands();
        if (extra.isEmpty()) return false;
        String collapsed = needsWhitespaceCollapse(normalized)
                ? MULTI_SPACE.matcher(normalized).replaceAll(" ")
                : normalized;
        for (String entry : extra) {
            if (CommandUtil.startsWithWord(collapsed, entry)) return true;
        }
        return false;
    }

    private static boolean needsWhitespaceCollapse(String s) {
        boolean prevSpace = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == ' ') {
                if (prevSpace) return true;
                prevSpace = true;
            } else if (Character.isWhitespace(c)) {
                return true;
            } else {
                prevSpace = false;
            }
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

        long cooldownMs = Math.max(30_000L, windowSeconds * 1000L);
        Long prevAlert = lastProbingAlertMs.get(player.getUniqueId());
        String summary = player.getName() + " triggered " + threshold
                + "+ blocked seed commands within " + windowSeconds + "s";
        plugin.getLogger().warning("Command-probing alert: " + summary + ".");
        if (shouldBroadcastProbingAlert(prevAlert, now, cooldownMs)) {
            lastProbingAlertMs.put(player.getUniqueId(), now);
            plugin.broadcastAlert("Command probing: " + summary);
        }

        DatabaseManager db = plugin.getDatabaseManager();
        if (db != null && cfg.isDatabaseLogEvents()) {
            db.logEvent(DatabaseManager.EventType.COMMAND_PROBING_FLAGGED,
                    player.getUniqueId().toString(), player.getName(), player.getWorld().getName(), summary);
        }
    }

    public static boolean shouldBroadcastProbingAlert(Long lastAlertMs, long nowMs, long cooldownMs) {
        return lastAlertMs == null || (nowMs - lastAlertMs) >= cooldownMs;
    }

    public void removePlayer(UUID uuid) {
        probingTimestamps.remove(uuid);
        lastProbingAlertMs.remove(uuid);
    }

    public void unregister() {
        HandlerList.unregisterAll(this);
        if (paperAsyncTabBridge != null) {
            HandlerList.unregisterAll(paperAsyncTabBridge);
        }
        probingTimestamps.clear();
        lastProbingAlertMs.clear();
    }

    private static final class PaperAsyncTabBridge implements Listener {
        private final CommandProtectionListener owner;
        PaperAsyncTabBridge(CommandProtectionListener owner) { this.owner = owner; }

        @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
        public void onAsyncTabComplete(AsyncTabCompleteEvent event) {
            if (!event.isCommand()) return;
            if (!(event.getSender() instanceof Player player)) return;

            var cfg = owner.plugin.getPluginConfig();
            boolean hideAdmin = cfg.isStealthMode() && !player.hasPermission(PERM_ADMIN_STATUS);
            boolean hideSeed = !player.hasPermission(PERM_BYPASS_SEED);
            if (!hideAdmin && !hideSeed) return;

            String buffer = event.getBuffer();
            String trimmed = (buffer != null) ? buffer.trim() : "";
            List<String> extra = cfg.getExtraBlockedCommands();
            if (!trimmed.isEmpty()) {
                int firstSpace = CommandUtil.indexOfWhitespace(trimmed);
                String rootToken = firstSpace >= 0 ? trimmed.substring(0, firstSpace) : trimmed;
                if ((hideSeed && (isBlockedLabel(rootToken, extra) || owner.isBlocked(trimmed)))
                        || (hideAdmin && isAdminCommandLabel(rootToken))) {
                    event.setCompletions(List.of());
                    event.setHandled(true);
                    return;
                }
            }

            String prefix = trimmed;
            java.util.function.Predicate<AsyncTabCompleteEvent.Completion> shouldHide = c -> {
                String suggestion = c.suggestion();
                return (hideSeed && (isBlockedLabel(suggestion, extra)
                        || (!prefix.isEmpty() && owner.isBlocked(prefix + " " + suggestion))))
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
    }
}
