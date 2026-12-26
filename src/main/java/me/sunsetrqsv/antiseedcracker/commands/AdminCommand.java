package me.sunsetrqsv.antiseedcracker.commands;

import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;
import me.sunsetrqsv.antiseedcracker.audit.WorldConfigAuditor;
import me.sunsetrqsv.antiseedcracker.database.DatabaseManager;
import me.sunsetrqsv.antiseedcracker.scheduler.FoliaSchedulerUtil;
import me.sunsetrqsv.antiseedcracker.util.PlatformUtil;
import me.sunsetrqsv.antiseedcracker.util.UpdateChecker;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class AdminCommand implements CommandExecutor, TabCompleter {

    private static final String PERM_STATUS = "antiseedcracker.admin.status";
    private static final String PERM_MANAGE = "antiseedcracker.admin.manage";

    private static final DateTimeFormatter TIME_FMT =
            DateTimeFormatter.ofPattern("MM-dd HH:mm:ss").withZone(ZoneOffset.UTC);

    private static final Component PREFIX =
            Component.text("[", NamedTextColor.DARK_GRAY)
                    .append(Component.text("ASC", NamedTextColor.AQUA))
                    .append(Component.text("] ", NamedTextColor.DARK_GRAY));

    private static final List<String> STATUS_SUBCOMMANDS =
            List.of("audit", "generate-salts", "status", "stats", "logs", "info", "help");
    private static final List<String> MANAGE_SUBCOMMANDS = List.of("reload", "toggle");

    private record ToggleSpec(String configPath, boolean defaultValue) {}

    private static final Map<String, ToggleSpec> TOGGLE_SPECS = buildToggleSpecs();

    private static Map<String, ToggleSpec> buildToggleSpecs() {
        Map<String, ToggleSpec> m = new LinkedHashMap<>();
        m.put("stealth",         new ToggleSpec("stealth_mode", true));
        m.put("login",           new ToggleSpec("seed_obfuscation.intercept_login", true));
        m.put("respawn",         new ToggleSpec("seed_obfuscation.intercept_respawn", true));
        m.put("rotateonrespawn", new ToggleSpec("seed_obfuscation.rotate_on_respawn", false));
        m.put("enchantrng",      new ToggleSpec("enchantment_rng.enabled", true));
        m.put("enchantpacket",   new ToggleSpec("enchantment_rng.mask_window_property", true));
        m.put("lootrng",         new ToggleSpec("loot_rng.enabled", true));
        m.put("auditor",         new ToggleSpec("config_auditor.enabled", true));
        m.put("endspikes",       new ToggleSpec("structure_protection.end_spikes.enabled", false));
        m.put("endcities",       new ToggleSpec("structure_protection.end_cities.enabled", false));
        m.put("locate",          new ToggleSpec("structure_protection.spoof_locate_command.enabled", true));
        m.put("eyeofender",      new ToggleSpec("eye_of_ender_protection.enabled", false));
        m.put("integrity",       new ToggleSpec("seed_integrity_monitor.enabled", true));
        m.put("slime",           new ToggleSpec("slime_chunk_obfuscation.enabled", false));
        m.put("recon",           new ToggleSpec("structure_recon_monitor.enabled", true));
        m.put("treasuremap",     new ToggleSpec("treasure_map_protection.enabled", true));
        m.put("mapcomponents",   new ToggleSpec("treasure_map_protection.scrub_item_components", true));
        m.put("merchantmaps",    new ToggleSpec("treasure_map_protection.scrub_merchant_offers", true));
        m.put("entitymaps",      new ToggleSpec("treasure_map_protection.scrub_entity_metadata", true));
        m.put("database",        new ToggleSpec("database.enabled", true));
        m.put("probing",         new ToggleSpec("command_probing_monitor.enabled", true));
        return Collections.unmodifiableMap(m);
    }

    private final AntiSeedCrackerPlugin plugin;

    public AdminCommand(AntiSeedCrackerPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (sender instanceof Player && !sender.hasPermission(PERM_STATUS) && !sender.hasPermission(PERM_MANAGE)) {
            if (plugin.getPluginConfig().isStealthMode()) {
                sender.sendMessage(Component.translatable("command.unknown.command", NamedTextColor.RED));
            } else {
                sender.sendMessage(msg(Component.text("You do not have permission to use this command.", NamedTextColor.RED)));
            }
            return true;
        }
        if (args.length == 0) {
            handleHelp(sender);
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "audit"          -> runIfPermitted(sender, PERM_STATUS, () -> handleAudit(sender));
            case "generate-salts" -> runIfPermitted(sender, PERM_STATUS, () -> handleGenerateSalts(sender));
            case "reload"         -> runIfPermitted(sender, PERM_MANAGE, () -> handleReload(sender));
            case "toggle"         -> runIfPermitted(sender, PERM_MANAGE, () -> handleToggle(sender, args));
            case "status"         -> runIfPermitted(sender, PERM_STATUS, () -> handleStatus(sender));
            case "stats"          -> runIfPermitted(sender, PERM_STATUS, () -> handleStats(sender));
            case "logs"           -> runIfPermitted(sender, PERM_STATUS, () -> handleLogs(sender, args));
            case "info"           -> runIfPermitted(sender, PERM_STATUS, () -> handleInfo(sender));
            case "help"           -> runIfPermitted(sender, PERM_STATUS, () -> handleHelp(sender));
            default               -> handleHelp(sender);
        }
        return true;
    }

    private void runIfPermitted(CommandSender sender, String permission, Runnable action) {
        if (!sender.hasPermission(permission)) {
            sender.sendMessage(msg(Component.text("No permission.", NamedTextColor.RED)));
            return;
        }
        action.run();
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            String partial = args[0].toLowerCase(Locale.ROOT);
            List<String> options = new ArrayList<>();
            if (sender.hasPermission(PERM_STATUS)) options.addAll(STATUS_SUBCOMMANDS);
            if (sender.hasPermission(PERM_MANAGE)) options.addAll(MANAGE_SUBCOMMANDS);
            return options.stream().filter(s -> s.startsWith(partial)).toList();
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("toggle") && sender.hasPermission(PERM_MANAGE)) {
            String partial = args[1].toLowerCase(Locale.ROOT);
            return TOGGLE_SPECS.keySet().stream().filter(s -> s.startsWith(partial)).toList();
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("toggle") && sender.hasPermission(PERM_MANAGE)) {
            String partial = args[2].toLowerCase(Locale.ROOT);
            return Arrays.asList("true", "false").stream().filter(s -> s.startsWith(partial)).toList();
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("logs") && sender.hasPermission(PERM_STATUS)) {
            return List.of("10", "20", "50");
        }
        return Collections.emptyList();
    }

    private void handleGenerateSalts(CommandSender sender) {
        sender.sendMessage(Component.empty());
        sender.sendMessage(msg(Component.text(
                "━━ Generated Random Structure Salts (apply BEFORE world creation) ━━", NamedTextColor.GOLD)));
        sender.sendMessage(Component.text("world-settings:\n  default:", NamedTextColor.GRAY));
        for (String line : WorldConfigAuditor.generateRandomSpigotSalts()) {
            sender.sendMessage(Component.text(line, NamedTextColor.WHITE));
        }
        sender.sendMessage(msg(Component.text(
                "Never change these on an existing world or chunk borders will clip structures.",
                NamedTextColor.YELLOW)));
        sender.sendMessage(Component.empty());
    }

    private void handleAudit(CommandSender sender) {
        var root = plugin.resolveServerRoot();
        if (sender instanceof Player player) {
            sender.sendMessage(msg(Component.text("Running server config security audit...", NamedTextColor.YELLOW)));
            FoliaSchedulerUtil.runAsync(plugin, () -> {
                WorldConfigAuditor.AuditReport report = WorldConfigAuditor.auditServerRoot(root);
                FoliaSchedulerUtil.runForEntity(plugin, player, () -> {
                    if (player.isOnline()) sendAuditReport(player, report);
                });
            });
        } else {
            sendAuditReport(sender, WorldConfigAuditor.auditServerRoot(root));
        }
    }

    private void sendAuditReport(CommandSender sender, WorldConfigAuditor.AuditReport report) {
        String grade = report.grade();
        NamedTextColor gradeColor = switch (grade) {
            case "A+", "A" -> NamedTextColor.GREEN;
            case "B"       -> NamedTextColor.YELLOW;
            default        -> NamedTextColor.RED;
        };

        sender.sendMessage(Component.empty());
        sender.sendMessage(msg(Component.text("━━ Worldgen Seed Security Audit ━━", NamedTextColor.GOLD)));
        sender.sendMessage(msg(Component.text("Posture Grade: ", NamedTextColor.GRAY)
                .append(Component.text(grade, gradeColor))));

        if (report.paperStructureSeedsRandom()) {
            sender.sendMessage(statusLine("Paper 26.4+ structure-seeds.generate-random-seeds-for-all", true));
        } else if (report.spigotFound()) {
            sender.sendMessage(msg(Component.text("spigot.yml structure salts randomized: ", NamedTextColor.GRAY)
                    .append(Component.text(report.randomizedSpigotSalts() + "/" + report.totalSpigotSalts(),
                            report.exposedSpigotSalts().isEmpty() ? NamedTextColor.GREEN : NamedTextColor.YELLOW))));
            if (!report.exposedSpigotSalts().isEmpty()) {
                int show = Math.min(8, report.exposedSpigotSalts().size());
                String preview = String.join(", ", report.exposedSpigotSalts().subList(0, show));
                if (report.exposedSpigotSalts().size() > show) {
                    preview += " (+" + (report.exposedSpigotSalts().size() - show) + " more)";
                }
                sender.sendMessage(msg(Component.text("Exposed vanilla salts: ", NamedTextColor.RED)
                        .append(Component.text(preview, NamedTextColor.WHITE))));
            }
        } else {
            sender.sendMessage(msg(Component.text("spigot.yml not found in server root.", NamedTextColor.GRAY)));
        }

        if (report.paperDefaultsFound()) {
            sender.sendMessage(statusLine("Paper feature-seeds.generate-random-seeds-for-all",
                    report.paperFeatureSeedsRandom()));
            sender.sendMessage(Component.text("  ")
                    .append(Component.text("Paper anticheat.anti-xray", NamedTextColor.GRAY))
                    .append(Component.text(": ", NamedTextColor.DARK_GRAY))
                    .append(report.paperAntiXrayEnabled()
                            ? Component.text("enabled (engine-mode " + report.paperAntiXrayEngineMode() + ")",
                                    NamedTextColor.GREEN)
                            : Component.text("disabled", NamedTextColor.RED)));
        } else {
            sender.sendMessage(msg(Component.text(
                    "config/paper-world-defaults.yml not found.", NamedTextColor.GRAY)));
        }

        if (report.weakStringLevelSeed()) {
            sender.sendMessage(msg(Component.text(
                    "WARNING: server.properties 'level-seed' is a non-numeric string (32-bit String.hashCode entropy). "
                            + "Leave it blank or use a full 64-bit signed long on new worlds.",
                    NamedTextColor.RED)));
        }
        if (report.paperDualRandomBugRisk()) {
            sender.sendMessage(msg(Component.text(
                    "WARNING (Paper 26.4 bug #14587): Enabling both structure-seeds and feature-seeds "
                            + "auto-randomizers together can silently skip the 261 feature seeds. "
                            + "Fix: enable structure-seeds alone -> restart -> switch to feature-seeds alone -> restart.",
                    NamedTextColor.RED)));
        } else if (report.paperFeatureSeedsRandom() && !report.structuresHardened()) {
            sender.sendMessage(msg(Component.text(
                    "NOTE (Paper #14236): feature-seeds does NOT randomize structure salts. "
                            + "Run '/asc generate-salts' before creating a new world.",
                    NamedTextColor.YELLOW)));
        }
        sender.sendMessage(Component.empty());
    }

    private void handleLogs(CommandSender sender, String[] args) {
        DatabaseManager db = plugin.getDatabaseManager();
        if (db == null) {
            sender.sendMessage(msg(Component.text("Audit log is disabled.", NamedTextColor.RED)));
            return;
        }
        int limit = 10;
        if (args.length >= 2) {
            try {
                limit = Math.max(1, Math.min(50, Integer.parseInt(args[1])));
            } catch (NumberFormatException e) {
                sender.sendMessage(msg(Component.text("Limit must be 1–50.", NamedTextColor.RED)));
                return;
            }
        }
        final int finalLimit = limit;
        if (sender instanceof Player player) {
            FoliaSchedulerUtil.runAsync(plugin, () -> {
                List<DatabaseManager.AuditRecord> records = db.getRecentEvents(finalLimit);
                FoliaSchedulerUtil.runForEntity(plugin, player, () -> {
                    if (player.isOnline()) sendLogs(player, records);
                });
            });
        } else {
            sendLogs(sender, db.getRecentEvents(finalLimit));
        }
    }

    private void sendLogs(CommandSender sender, List<DatabaseManager.AuditRecord> records) {
        sender.sendMessage(Component.empty());
        sender.sendMessage(msg(Component.text("━━ Recent Audit Events (" + records.size() + ") ━━", NamedTextColor.GOLD)));
        if (records.isEmpty()) {
            sender.sendMessage(msg(Component.text("No events recorded yet.", NamedTextColor.GRAY)));
        } else {
            for (DatabaseManager.AuditRecord r : records) {
                String ts = r.timestampMs() > 0
                        ? TIME_FMT.format(Instant.ofEpochMilli(r.timestampMs()))
                        : "--";
                sender.sendMessage(Component.text("  [" + ts + "] ", NamedTextColor.DARK_GRAY)
                        .append(Component.text(r.eventType(), NamedTextColor.AQUA))
                        .append(Component.text(" " + r.playerName() + ": ", NamedTextColor.WHITE))
                        .append(Component.text(r.detail(), NamedTextColor.GRAY)));
            }
        }
        sender.sendMessage(Component.empty());
    }

    private void handleReload(CommandSender sender) {
        try {
            plugin.reload();
            sender.sendMessage(msg(Component.text("Reloaded.", NamedTextColor.GREEN)));
        } catch (Exception e) {
            sender.sendMessage(msg(Component.text("Reload failed: " + e.getMessage(), NamedTextColor.RED)));
            plugin.getLogger().severe("[AntiSeedCracker] Reload exception: " + e.getMessage());
        }
    }

    private void handleToggle(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(msg(Component.text("Usage: /asc toggle <feature> [true|false]", NamedTextColor.YELLOW)));
            sender.sendMessage(msg(Component.text("Features: " + String.join(", ", TOGGLE_SPECS.keySet()), NamedTextColor.GRAY)));
            return;
        }
        String feature = args[1].toLowerCase(Locale.ROOT);
        ToggleSpec spec = TOGGLE_SPECS.get(feature);
        if (spec == null) {
            sender.sendMessage(msg(Component.text("Unknown feature '" + feature + "'.", NamedTextColor.RED)));
            return;
        }

        boolean newValue;
        if (args.length >= 3) {
            if (!args[2].equalsIgnoreCase("true") && !args[2].equalsIgnoreCase("false")) {
                sender.sendMessage(msg(Component.text("Value must be 'true' or 'false'.", NamedTextColor.RED)));
                return;
            }
            newValue = Boolean.parseBoolean(args[2]);
        } else {
            newValue = !plugin.getConfig().getBoolean(spec.configPath(), spec.defaultValue());
        }

        plugin.getConfig().set(spec.configPath(), newValue);
        plugin.saveConfig();
        try {
            plugin.reload();
            sender.sendMessage(msg(Component.text(feature + " -> ", NamedTextColor.AQUA)
                    .append(Component.text(String.valueOf(newValue),
                            newValue ? NamedTextColor.GREEN : NamedTextColor.RED))));
        } catch (Exception e) {
            sender.sendMessage(msg(Component.text("Reload failed: " + e.getMessage(), NamedTextColor.RED)));
        }
    }

    private void handleStatus(CommandSender sender) {
        var cfg = plugin.getPluginConfig();
        sender.sendMessage(Component.empty());
        sender.sendMessage(msg(Component.text("━━ AntiSeedCracker v"
                + plugin.getPluginMeta().getVersion() + " ━━", NamedTextColor.GOLD)));
        sender.sendMessage(statusLine("Stealth Mode",               cfg.isStealthMode()));
        sender.sendMessage(statusLine("Login / Respawn Spoof",      cfg.isInterceptLogin() || cfg.isInterceptRespawn()));
        sender.sendMessage(statusLine("Enchant RNG + Window Mask",  cfg.isEnchantmentRngEnabled() && cfg.isMaskEnchantWindowProperty()));
        sender.sendMessage(statusLine("Loot-Order RNG Shuffle",     cfg.isLootRngEnabled()));
        sender.sendMessage(statusLine("Map Scrub (5-Channel)",      cfg.isTreasureMapProtectionEnabled()));
        sender.sendMessage(statusLine("Structure Recon Monitor",    cfg.isStructureReconMonitorEnabled()));
        sender.sendMessage(statusLine("Command Probing Monitor",    cfg.isCommandProbingMonitorEnabled()));
        sender.sendMessage(statusLine("/locate Spoof",              cfg.isSpoofLocateEnabled()));
        sender.sendMessage(statusLine("End Spikes / End Cities",    cfg.isEndSpikesEnabled() || cfg.isEndCitiesEnabled()));
        sender.sendMessage(statusLine("Eye of Ender / Slime",       cfg.isEyeOfEnderEnabled() || cfg.isSlimeChunkObfuscationEnabled()));
        sender.sendMessage(statusLine("Audit Log (TSV)",            plugin.getDatabaseManager() != null));
        sender.sendMessage(Component.empty());
    }

    private void handleStats(CommandSender sender) {
        DatabaseManager db = plugin.getDatabaseManager();
        if (db == null) {
            sender.sendMessage(msg(Component.text("Audit log is disabled.", NamedTextColor.RED)));
            return;
        }
        if (sender instanceof Player player) {
            FoliaSchedulerUtil.runAsync(plugin, () -> {
                Map<String, Long> stats = db.getStats();
                FoliaSchedulerUtil.runForEntity(plugin, player, () -> {
                    if (player.isOnline()) sendStats(player, stats);
                });
            });
        } else {
            sendStats(sender, db.getStats());
        }
    }

    private void sendStats(CommandSender sender, Map<String, Long> stats) {
        sender.sendMessage(Component.empty());
        sender.sendMessage(msg(Component.text("━━ Protection Statistics ━━", NamedTextColor.GOLD)));
        if (stats.isEmpty()) {
            sender.sendMessage(msg(Component.text("No events recorded yet.", NamedTextColor.GRAY)));
        } else {
            for (Map.Entry<String, Long> e : stats.entrySet()) {
                String label = e.getKey().replace('_', ' ').toLowerCase(Locale.ROOT);
                label = Character.toUpperCase(label.charAt(0)) + label.substring(1);
                sender.sendMessage(Component.text("  ", NamedTextColor.DARK_GRAY)
                        .append(Component.text(label + ": ", NamedTextColor.GRAY))
                        .append(Component.text(String.valueOf(e.getValue()), NamedTextColor.WHITE)));
            }
        }
        sender.sendMessage(Component.empty());
    }

    private void handleInfo(CommandSender sender) {
        UpdateChecker uc = plugin.getUpdateChecker();
        sender.sendMessage(Component.empty());
        sender.sendMessage(msg(Component.text("━━ AntiSeedCracker Info ━━", NamedTextColor.GOLD)));
        sender.sendMessage(msg(Component.text("Version:  " + plugin.getPluginMeta().getVersion(), NamedTextColor.WHITE)));
        sender.sendMessage(msg(Component.text("Platform: " + PlatformUtil.name(), NamedTextColor.WHITE)));
        if (uc != null && !uc.isUpToDate() && uc.getLatestVersion() != null) {
            sender.sendMessage(msg(Component.text("Update:   v" + uc.getLatestVersion() + " available", NamedTextColor.YELLOW)));
        }
        sender.sendMessage(Component.empty());
    }

    private void handleHelp(CommandSender sender) {
        sender.sendMessage(Component.empty());
        sender.sendMessage(msg(Component.text("━━ AntiSeedCracker Commands ━━", NamedTextColor.GOLD)));
        if (sender.hasPermission(PERM_STATUS)) {
            sender.sendMessage(helpLine("/asc audit",          "Audit spigot.yml, Paper 26.1–26.4 & level-seed"));
            sender.sendMessage(helpLine("/asc generate-salts", "Print 21 SecureRandom structure salts for new worlds"));
            sender.sendMessage(helpLine("/asc status",         "Show active protection layers"));
            sender.sendMessage(helpLine("/asc stats",          "Show audit log event totals"));
            sender.sendMessage(helpLine("/asc logs [limit]",   "Show 1–50 most recent audit events"));
            sender.sendMessage(helpLine("/asc info",           "Show version and platform"));
        }
        if (sender.hasPermission(PERM_MANAGE)) {
            sender.sendMessage(helpLine("/asc reload", "Reload config and restart listeners"));
            sender.sendMessage(helpLine("/asc toggle <feature> [true|false]", "Toggle a feature live"));
        }
        sender.sendMessage(Component.empty());
    }

    private static Component helpLine(String usage, String description) {
        return Component.text("  " + usage + " ", NamedTextColor.WHITE)
                .append(Component.text("- " + description, NamedTextColor.GRAY));
    }

    private static Component msg(Component body) {
        return PREFIX.append(body);
    }

    private static Component statusLine(String label, boolean enabled) {
        return Component.text("  ")
                .append(Component.text(label, NamedTextColor.GRAY))
                .append(Component.text(": ", NamedTextColor.DARK_GRAY))
                .append(enabled
                        ? Component.text("enabled", NamedTextColor.GREEN)
                        : Component.text("disabled", NamedTextColor.RED));
    }
}
