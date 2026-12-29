package me.sunsetrqsv.antiseedcracker.commands;

import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;
import me.sunsetrqsv.antiseedcracker.audit.WorldConfigAuditor;
import me.sunsetrqsv.antiseedcracker.database.DatabaseManager;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor.PlayerInspectSnapshot;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor.ReconEvaluation;
import me.sunsetrqsv.antiseedcracker.report.DiagnosticReportGenerator;
import me.sunsetrqsv.antiseedcracker.report.DiagnosticReportGenerator.GeneratedBundle;
import me.sunsetrqsv.antiseedcracker.report.DiagnosticReportGenerator.ReportSnapshot;
import me.sunsetrqsv.antiseedcracker.scheduler.FoliaSchedulerUtil;
import me.sunsetrqsv.antiseedcracker.util.PlatformUtil;
import me.sunsetrqsv.antiseedcracker.util.UpdateChecker;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier.CheckResult;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier.VerificationReport;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.io.File;
import java.nio.file.Path;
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
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class AdminCommand implements CommandExecutor, TabCompleter {

    private static final String PERM_STATUS  = "antiseedcracker.admin.status";
    private static final String PERM_MANAGE  = "antiseedcracker.admin.manage";
    private static final String PERM_VERIFY  = "antiseedcracker.admin.verify";
    private static final String PERM_REPORT  = "antiseedcracker.admin.report";
    private static final String PERM_INSPECT = "antiseedcracker.admin.inspect";

    private static final long VERIFY_COOLDOWN_MS = 2_000L;

    private static final DateTimeFormatter TIME_FMT =
            DateTimeFormatter.ofPattern("MM-dd HH:mm:ss").withZone(ZoneOffset.UTC);

    private static final Component PREFIX =
            Component.text("[", NamedTextColor.DARK_GRAY)
                    .append(Component.text("ASC", NamedTextColor.AQUA))
                    .append(Component.text("] ", NamedTextColor.DARK_GRAY));

    private static final List<String> STATUS_SUBCOMMANDS =
            List.of("audit", "generate-salts", "status", "stats", "logs", "info", "help");
    private static final List<String> MANAGE_SUBCOMMANDS = List.of("reload", "toggle");

    public record ToggleSpec(String configPath, boolean defaultValue) {}

    private static final Map<String, ToggleSpec> TOGGLE_SPECS = buildToggleSpecs();

    private static Map<String, ToggleSpec> buildToggleSpecs() {
        Map<String, ToggleSpec> m = new LinkedHashMap<>();
        m.put("stealth",         new ToggleSpec("stealth_mode", true));
        m.put("login",           new ToggleSpec("seed_obfuscation.intercept_login", true));
        m.put("respawn",         new ToggleSpec("seed_obfuscation.intercept_respawn", true));
        m.put("rotateonrespawn", new ToggleSpec("seed_obfuscation.rotate_on_respawn", false));
        m.put("globalsounds",    new ToggleSpec("coordinate_protection.spoof_global_sounds", true));
        m.put("thunder",         new ToggleSpec("coordinate_protection.spoof_distant_thunder", true));
        m.put("enchantrng",      new ToggleSpec("enchantment_rng.enabled", true));
        m.put("enchantpacket",   new ToggleSpec("enchantment_rng.mask_window_property", true));
        m.put("lootrng",         new ToggleSpec("loot_rng.enabled", true));
        m.put("auditor",         new ToggleSpec("config_auditor.enabled", true));
        m.put("endspikes",       new ToggleSpec("structure_protection.end_spikes.enabled", true));
        m.put("endcities",       new ToggleSpec("structure_protection.end_cities.enabled", true));
        m.put("locate",          new ToggleSpec("structure_protection.spoof_locate_command.enabled", true));
        m.put("eyeofender",      new ToggleSpec("eye_of_ender_protection.enabled", true));
        m.put("integrity",       new ToggleSpec("seed_integrity_monitor.enabled", true));
        m.put("slime",           new ToggleSpec("slime_chunk_obfuscation.enabled", false));
        m.put("recon",           new ToggleSpec("structure_recon_monitor.enabled", true));
        m.put("treasuremap",     new ToggleSpec("treasure_map_protection.enabled", true));
        m.put("mapcomponents",   new ToggleSpec("treasure_map_protection.scrub_item_components", true));
        m.put("merchantmaps",    new ToggleSpec("treasure_map_protection.scrub_merchant_offers", true));
        m.put("entitymaps",      new ToggleSpec("treasure_map_protection.scrub_entity_metadata", true));
        m.put("mappixels",       new ToggleSpec("treasure_map_protection.scrub_map_pixels", false));
        m.put("database",        new ToggleSpec("database.enabled", true));
        m.put("probing",         new ToggleSpec("command_probing_monitor.enabled", true));
        return Collections.unmodifiableMap(m);
    }

    public static Map<String, ToggleSpec> getToggleSpecs() {
        return TOGGLE_SPECS;
    }

    private final AntiSeedCrackerPlugin plugin;
    private final Map<UUID, Long> lastVerifyMs = new ConcurrentHashMap<>();

    public AdminCommand(AntiSeedCrackerPlugin plugin) {
        this.plugin = plugin;
    }

    private boolean hasAnyAccess(CommandSender sender) {
        return !(sender instanceof Player)
                || sender.hasPermission(PERM_STATUS)
                || sender.hasPermission(PERM_MANAGE)
                || sender.hasPermission(PERM_VERIFY)
                || sender.hasPermission(PERM_REPORT)
                || sender.hasPermission(PERM_INSPECT);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!hasAnyAccess(sender)) {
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
            case "verify"         -> runIfPermitted(sender, PERM_VERIFY, () -> handleVerify(sender));
            case "report"         -> runIfPermitted(sender, PERM_REPORT, () -> handleReport(sender));
            case "inspect"        -> runIfPermitted(sender, PERM_INSPECT, () -> handleInspect(sender, args));
            case "audit"          -> runIfPermitted(sender, PERM_STATUS, () -> handleAudit(sender));
            case "generate-salts" -> runIfPermitted(sender, PERM_STATUS, () -> handleGenerateSalts(sender, args));
            case "reload"         -> runIfPermitted(sender, PERM_MANAGE, () -> handleReload(sender));
            case "toggle"         -> runIfPermitted(sender, PERM_MANAGE, () -> handleToggle(sender, args));
            case "status"         -> runIfPermitted(sender, PERM_STATUS, () -> handleStatus(sender));
            case "stats"          -> runIfPermitted(sender, PERM_STATUS, () -> handleStats(sender));
            case "logs"           -> runIfPermitted(sender, PERM_STATUS, () -> handleLogs(sender, args));
            case "info"           -> runIfPermitted(sender, PERM_STATUS, () -> handleInfo(sender));
            case "help"           -> handleHelp(sender);
            default               -> handleHelp(sender);
        }
        return true;
    }

    private void runIfPermitted(CommandSender sender, String permission, Runnable action) {
        if (!sender.hasPermission(permission)) {
            if (sender instanceof Player && plugin.getPluginConfig().isStealthMode()) {
                sender.sendMessage(Component.translatable("command.unknown.command", NamedTextColor.RED));
            } else {
                sender.sendMessage(msg(Component.text("No permission.", NamedTextColor.RED)));
            }
            return;
        }
        action.run();
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            String partial = args[0].toLowerCase(Locale.ROOT);
            List<String> options = new ArrayList<>();
            if (sender.hasPermission(PERM_VERIFY))  options.add("verify");
            if (sender.hasPermission(PERM_REPORT))  options.add("report");
            if (sender.hasPermission(PERM_INSPECT)) options.add("inspect");
            if (sender.hasPermission(PERM_STATUS))  options.addAll(STATUS_SUBCOMMANDS);
            if (sender.hasPermission(PERM_MANAGE))  options.addAll(MANAGE_SUBCOMMANDS);
            return options.stream().filter(s -> s.startsWith(partial)).toList();
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("inspect") && sender.hasPermission(PERM_INSPECT)) {
            String partial = args[1].toLowerCase(Locale.ROOT);
            return Bukkit.getOnlinePlayers().stream()
                    .map(Player::getName)
                    .filter(name -> name.toLowerCase(Locale.ROOT).startsWith(partial))
                    .toList();
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("toggle") && sender.hasPermission(PERM_MANAGE)) {
            String partial = args[1].toLowerCase(Locale.ROOT);
            return TOGGLE_SPECS.keySet().stream().filter(s -> s.startsWith(partial)).toList();
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("toggle") && sender.hasPermission(PERM_MANAGE)) {
            String partial = args[2].toLowerCase(Locale.ROOT);
            return Arrays.asList("true", "false").stream().filter(s -> s.startsWith(partial)).toList();
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("generate-salts") && sender.hasPermission(PERM_STATUS)) {
            String partial = args[1].toLowerCase(Locale.ROOT);
            return List.of("paper", "spigot").stream().filter(s -> s.startsWith(partial)).toList();
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("logs") && sender.hasPermission(PERM_STATUS)) {
            return List.of("10", "20", "50");
        }
        return Collections.emptyList();
    }

    private void handleVerify(CommandSender sender) {
        if (sender instanceof Player player) {
            long now = System.currentTimeMillis();
            Long prev = lastVerifyMs.get(player.getUniqueId());
            if (prev != null && (now - prev) < VERIFY_COOLDOWN_MS) {
                sender.sendMessage(msg(Component.text("Please wait a moment before running /asc verify again.", NamedTextColor.YELLOW)));
                return;
            }
            lastVerifyMs.put(player.getUniqueId(), now);
            if (lastVerifyMs.size() > 256) {
                lastVerifyMs.entrySet().removeIf(e -> now - e.getValue() >= VERIFY_COOLDOWN_MS);
            }
        }

        VerificationReport report = plugin.getApi() != null ? plugin.getApi().verifyProtections() : ProtectionVerifier.verifyLive(plugin);
        double totalMs = report.totalDurationMicros() / 1000.0;

        sender.sendMessage(Component.empty());
        sender.sendMessage(msg(Component.text(String.format(Locale.ROOT,
                "━━ Protection Verification (%d/%d active PASS · %d WARN · %d FAIL · %d OPT-IN · %.2fms) ━━",
                report.activePassed(), report.activeTotal(),
                report.warnings(), report.failures(), report.optIns(), totalMs), NamedTextColor.GOLD)));

        for (CheckResult c : report.checks()) {
            NamedTextColor badgeColor = switch (c.status()) {
                case PASS -> NamedTextColor.GREEN;
                case PASS_NATIVE -> NamedTextColor.AQUA;
                case WARNING -> NamedTextColor.YELLOW;
                case FAIL -> NamedTextColor.RED;
                case OPT_IN, UNVERIFIED -> NamedTextColor.GRAY;
            };
            String badge = switch (c.status()) {
                case PASS -> "[PASS]";
                case PASS_NATIVE -> "[NATIVE]";
                case WARNING -> "[WARN]";
                case FAIL -> "[FAIL]";
                case OPT_IN -> "[OPT-IN]";
                case UNVERIFIED -> "[UNVERIFIED]";
            };
            sender.sendMessage(Component.text("  " + badge + " ", badgeColor)
                    .append(Component.text(c.label() + ": ", NamedTextColor.WHITE))
                    .append(Component.text(c.summary(), NamedTextColor.GRAY)));
        }
        sender.sendMessage(Component.empty());
    }

    private void handleReport(CommandSender sender) {
        DiagnosticReportGenerator gen = plugin.getDiagnosticReportGenerator();
        boolean isConsole = !(sender instanceof Player);
        UUID senderId = sender instanceof Player p ? p.getUniqueId() : null;

        long waitSec = gen.checkCooldownRemainingSeconds(senderId, isConsole);
        if (waitSec > 0L) {
            sender.sendMessage(msg(Component.text(
                    "Report cooldown active (" + waitSec + "s remaining).", NamedTextColor.YELLOW)));
            return;
        }
        if (!gen.tryAcquireSlot(senderId, isConsole)) {
            sender.sendMessage(msg(Component.text(
                    "A diagnostic report is already being generated.", NamedTextColor.YELLOW)));
            return;
        }

        try {
            VerificationReport verification = ProtectionVerifier.verifyLive(plugin);
            ReportSnapshot baseSnapshot = DiagnosticReportGenerator.captureSnapshot(plugin, verification);
            DatabaseManager db = plugin.getDatabaseManager();
            Path reportsDir = plugin.getDataFolder().toPath().resolve("reports");

            sender.sendMessage(msg(Component.text("Generating sanitized HTML + JSON report...", NamedTextColor.YELLOW)));
            FoliaSchedulerUtil.runAsync(plugin, () -> {
                try {
                    ReportSnapshot enriched = DiagnosticReportGenerator.enrichWithDatabaseStats(baseSnapshot, db);
                    GeneratedBundle bundle = DiagnosticReportGenerator.writeBundle(reportsDir, enriched);
                    Runnable reply = () -> {
                        sender.sendMessage(msg(Component.text("Sanitized GitHub report generated (ID: "
                                + bundle.reportId() + "):", NamedTextColor.GREEN)));
                        sender.sendMessage(Component.text("  JSON: ", NamedTextColor.GRAY)
                                .append(Component.text(bundle.relativeJsonPath() + " (" + bundle.jsonBytes() + " B)", NamedTextColor.WHITE)));
                        sender.sendMessage(Component.text("  HTML: ", NamedTextColor.GRAY)
                                .append(Component.text(bundle.relativeHtmlPath() + " (" + bundle.htmlBytes() + " B)", NamedTextColor.WHITE)));
                        sender.sendMessage(msg(Component.text(
                                "Seeds, secret.key, IPs, paths, player PII, and raw logs are excluded. Review before posting publicly.",
                                NamedTextColor.GRAY)));
                    };
                    deliverToSender(sender, reply);
                } catch (Exception e) {
                    plugin.getLogger().warning("Report generation failed: " + e.getMessage());
                    deliverToSender(sender, () -> sender.sendMessage(msg(Component.text(
                            "Report generation failed. Check server console for details.", NamedTextColor.RED))));
                } finally {
                    gen.releaseSlot();
                }
            });
        } catch (Throwable t) {
            gen.releaseSlot();
            plugin.getLogger().warning("Could not start report generation: " + t.getMessage());
            sender.sendMessage(msg(Component.text(
                    "Report generation failed to start. Check server console for details.", NamedTextColor.RED)));
        }
    }

    private void handleInspect(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(msg(Component.text("Usage: /asc inspect <PlayerName>", NamedTextColor.YELLOW)));
            return;
        }
        StructureReconMonitor monitor = plugin.getStructureReconMonitor();
        if (monitor == null) {
            sender.sendMessage(msg(Component.text("Structure Recon Monitor is disabled.", NamedTextColor.RED)));
            return;
        }

        String targetName = args[1];
        Player onlineTarget = Bukkit.getPlayerExact(targetName);
        UUID targetUuid = onlineTarget != null ? onlineTarget.getUniqueId() : null;
        PlayerInspectSnapshot snap = monitor.inspectPlayer(targetUuid, targetName);

        if (snap == null) {
            sender.sendMessage(msg(Component.text(
                    "No Recon 2.0 telemetry recorded for '" + targetName + "' in the active window (normal behavior).",
                    NamedTextColor.GRAY)));
            return;
        }

        ReconEvaluation ev = snap.evaluation();
        NamedTextColor tierColor = switch (ev.tier()) {
            case NORMAL -> NamedTextColor.GREEN;
            case ELEVATED -> NamedTextColor.YELLOW;
            case SUSPICIOUS -> NamedTextColor.RED;
        };

        sender.sendMessage(Component.empty());
        sender.sendMessage(msg(Component.text("━━ Recon Intelligence 2.0: " + snap.playerName()
                + (snap.online() ? " (online)" : " (offline)") + " ━━", NamedTextColor.GOLD)));
        sender.sendMessage(Component.text("  Assessment: ", NamedTextColor.GRAY)
                .append(Component.text(ev.tier().name(), tierColor))
                .append(Component.text(String.format(Locale.ROOT,
                        " (Score %.1f/100 | Alerts: %d | Alert-Only)", ev.score(), snap.totalAlerts()), NamedTextColor.WHITE)));
        sender.sendMessage(Component.text("  Info Gain : ", NamedTextColor.GRAY)
                .append(Component.text(String.format(Locale.ROOT,
                        "%.1f/40 (B_lift=%.0f/40, B_reg=%.0f/32, Shannon=%.1f bits)",
                        ev.infoGainComponent(), ev.liftableBits(), ev.regularBits(), ev.shannonBits()), NamedTextColor.WHITE)));
        sender.sendMessage(Component.text("  Diversity : ", NamedTextColor.GRAY)
                .append(Component.text(String.format(Locale.ROOT,
                        "%.1f/25 (D=%d types: %s)",
                        ev.diversityComponent(), ev.distinctTypes(),
                        ev.canonicalTypes().isEmpty() ? "none" : String.join(", ", ev.canonicalTypes())), NamedTextColor.WHITE)));
        sender.sendMessage(Component.text("  Kinematics: ", NamedTextColor.GRAY)
                .append(Component.text(String.format(Locale.ROOT,
                        "%.1f/20 (S=%.2f straightness, H=%.2f heading-entropy, K=%.2f)",
                        ev.kinematicsComponent(), ev.straightness(), ev.headingEntropyNormalized(), ev.kinematicsFactor()),
                        NamedTextColor.WHITE)));
        sender.sendMessage(Component.text("  Rate/Grace: ", NamedTextColor.GRAY)
                .append(Component.text(String.format(Locale.ROOT,
                        "%.1f/15 (%.2f struct/min | %d nav discounts | %d tp graces)",
                        ev.temporalComponent(), ev.ratePerMin(), ev.navDiscounts(), ev.teleportGraces()),
                        NamedTextColor.WHITE)));
        sender.sendMessage(Component.empty());
    }

    private void deliverToSender(CommandSender sender, Runnable task) {
        if (sender instanceof Player player) {
            FoliaSchedulerUtil.runForEntity(plugin, player, () -> {
                if (player.isOnline()) task.run();
            });
        } else {
            FoliaSchedulerUtil.runGlobal(plugin, task);
        }
    }

    private void handleGenerateSalts(CommandSender sender, String[] args) {
        File root = plugin.resolveServerRoot();
        boolean usePaperFormat;
        if (args.length >= 2 && args[1].equalsIgnoreCase("paper")) {
            usePaperFormat = true;
        } else if (args.length >= 2 && args[1].equalsIgnoreCase("spigot")) {
            usePaperFormat = false;
        } else {
            boolean hasSpigot = new File(root, "spigot.yml").isFile();
            boolean hasPaper = new File(new File(root, "config"), "paper-world-defaults.yml").isFile();
            usePaperFormat = !hasSpigot && hasPaper;
        }

        sender.sendMessage(Component.empty());
        if (usePaperFormat) {
            sender.sendMessage(msg(Component.text(
                    "━━ Generated Paper 26.4+ Structure Salts (config/paper-world-defaults.yml) ━━",
                    NamedTextColor.GOLD)));
            for (String line : WorldConfigAuditor.generateRandomPaper264Salts()) {
                sender.sendMessage(Component.text(line, NamedTextColor.WHITE));
            }
            sender.sendMessage(msg(Component.text(
                    "Tip: Use '/asc generate-salts spigot' for Paper 26.1-26.3 spigot.yml format.",
                    NamedTextColor.GRAY)));
        } else {
            sender.sendMessage(msg(Component.text(
                    "━━ Generated Legacy spigot.yml Structure Salts (apply BEFORE world creation) ━━",
                    NamedTextColor.GOLD)));
            sender.sendMessage(Component.text("world-settings:\n  default:", NamedTextColor.GRAY));
            for (String line : WorldConfigAuditor.generateRandomSpigotSalts()) {
                sender.sendMessage(Component.text(line, NamedTextColor.WHITE));
            }
            sender.sendMessage(msg(Component.text(
                    "Tip: Use '/asc generate-salts paper' for Paper 26.4+ paper-world-defaults.yml format.",
                    NamedTextColor.GRAY)));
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
                plugin.setLastAuditReport(report);
                FoliaSchedulerUtil.runForEntity(plugin, player, () -> {
                    if (player.isOnline()) sendAuditReport(player, report);
                });
            });
        } else {
            WorldConfigAuditor.AuditReport report = WorldConfigAuditor.auditServerRoot(root);
            plugin.setLastAuditReport(report);
            sendAuditReport(sender, report);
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
            sender.sendMessage(statusLine("Paper 26.4+ structure-seeds hardened", true));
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
            if (report.featureSeedsVerifiedInWorld()) {
                sender.sendMessage(Component.text("  ")
                        .append(Component.text("Per-dimension feature-seeds.features", NamedTextColor.GRAY))
                        .append(Component.text(": ", NamedTextColor.DARK_GRAY))
                        .append(Component.text(report.featureSeedsInWorldCount() + " generated", NamedTextColor.GREEN)));
            }
            sender.sendMessage(Component.text("  ")
                    .append(Component.text("Paper anticheat.anti-xray", NamedTextColor.GRAY))
                    .append(Component.text(": ", NamedTextColor.DARK_GRAY))
                    .append(report.paperAntiXrayEnabled()
                            ? Component.text("enabled (engine-mode " + report.paperAntiXrayEngineMode() + ")",
                                    NamedTextColor.GREEN)
                            : Component.text("disabled", NamedTextColor.RED)));
            if (!report.paperItemObfuscationEnabled()) {
                sender.sendMessage(msg(Component.text(
                        "TIP (ESP hardening): Enable anticheat.obfuscation.items.enable-item-obfuscation in "
                                + "config/paper-global.yml to hide worn armor enchants/durability and Shulker contents from ESP mods.",
                        NamedTextColor.GRAY)));
            }
            if (report.paperSanitizerBypassRisk()) {
                sender.sendMessage(msg(Component.text(
                        "WARNING (ESP/Exploit): config/paper-global.yml unsupported-settings."
                                + "oversized-item-component-sanitizer.dont-sanitize is non-empty.",
                        NamedTextColor.RED)));
            }
            if (report.paperLodestoneUnobfuscated()) {
                sender.sendMessage(msg(Component.text(
                        "NOTE (Compass coord leak): minecraft:lodestone_tracker is excluded from item obfuscation in paper-global.yml.",
                        NamedTextColor.YELLOW)));
            }
        } else {
            sender.sendMessage(msg(Component.text(
                    "config/paper-world-defaults.yml not found.", NamedTextColor.GRAY)));
        }

        if (report.bedrockDatapackDetected()) {
            sender.sendMessage(Component.text("  ")
                    .append(Component.text("Bedrock material_rule / noise_settings datapack", NamedTextColor.GRAY))
                    .append(Component.text(": ", NamedTextColor.DARK_GRAY))
                    .append(Component.text("detected", NamedTextColor.GREEN)));
        } else {
            sender.sendMessage(msg(Component.text(
                    "NOTE (Bedrock cracking): No bedrock material_rule/noise_settings datapack detected. "
                            + "On NEW worlds, a bedrock randomization datapack stops Nether_Bedrock_Cracker.",
                    NamedTextColor.GRAY)));
        }

        if (report.exposedPaperSlimeSeed()) {
            sender.sendMessage(msg(Component.text(
                    "WARNING: Paper entities.spawning.slime-chunk-seed is still vanilla default 987234911.",
                    NamedTextColor.RED)));
        }
        if (report.weakStringLevelSeed()) {
            sender.sendMessage(msg(Component.text(
                    "WARNING: server.properties 'level-seed' is low-entropy (string hashCode or short numeric seed). "
                            + "Leave it blank or use a full 64-bit signed long on new worlds.",
                    NamedTextColor.RED)));
        }
        if (report.paperDualRandomBugRisk()) {
            sender.sendMessage(msg(Component.text(
                    "WARNING (Paper 26.4 bug #14587): Both auto-randomizers are enabled and per-dimension "
                            + "feature-seeds.features has 0 entries. Fix: run '/asc generate-salts paper' or "
                            + "toggle structure-seeds off for one restart.",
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
                sender.sendMessage(msg(Component.text("Limit must be 1-50.", NamedTextColor.RED)));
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
            if (plugin.reload()) {
                sender.sendMessage(msg(Component.text("Reloaded.", NamedTextColor.GREEN)));
            } else {
                sender.sendMessage(msg(Component.text(
                        "Reload refused: config.yml has invalid YAML syntax. Keeping active configuration.",
                        NamedTextColor.RED)));
            }
        } catch (Exception e) {
            sender.sendMessage(msg(Component.text("Reload failed: " + e.getMessage(), NamedTextColor.RED)));
            plugin.getLogger().severe("Reload exception: " + e.getMessage());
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
            if (!plugin.reload()) {
                sender.sendMessage(msg(Component.text(
                        "config.yml was updated, but live reload was refused due to invalid YAML.",
                        NamedTextColor.RED)));
                return;
            }
            sender.sendMessage(msg(Component.text(feature + " -> ", NamedTextColor.AQUA)
                    .append(Component.text(String.valueOf(newValue),
                            newValue ? NamedTextColor.GREEN : NamedTextColor.RED))));
        } catch (Exception e) {
            plugin.getLogger().warning("Toggle reload failed: " + e.getMessage());
            sender.sendMessage(msg(Component.text(
                    "config.yml was updated, but live reload failed. Check server console.", NamedTextColor.RED)));
        }
    }

    private void handleStatus(CommandSender sender) {
        var cfg = plugin.getPluginConfig();
        sender.sendMessage(Component.empty());
        sender.sendMessage(msg(Component.text("━━ AntiSeedCracker v"
                + plugin.getPluginMeta().getVersion() + " ━━", NamedTextColor.GOLD)));
        sender.sendMessage(statusLine("Stealth Mode",                  cfg.isStealthMode()));
        sender.sendMessage(statusLine("Login / Respawn Spoof",         cfg.isInterceptLogin() || cfg.isInterceptRespawn()));
        sender.sendMessage(statusLine("Global Sound / Thunder Shield", cfg.isSpoofGlobalSounds() || cfg.isSpoofDistantThunder()));
        sender.sendMessage(statusLine("Enchant RNG + Netty Mask",      cfg.isEnchantmentRngEnabled() && cfg.isMaskEnchantWindowProperty()));
        sender.sendMessage(statusLine("Loot-Order RNG Shuffle",        cfg.isLootRngEnabled()));
        sender.sendMessage(statusLine("Map Scrub (8-Channel)",         cfg.isTreasureMapProtectionEnabled()));
        sender.sendMessage(statusLine("Structure Recon Monitor v2.0",  cfg.isStructureReconMonitorEnabled()));
        sender.sendMessage(statusLine("Command Probing Monitor",       cfg.isCommandProbingMonitorEnabled()));
        sender.sendMessage(statusLine("/locate Spoof",                 cfg.isSpoofLocateEnabled()));
        sender.sendMessage(statusLine("End Spikes / End Cities",       cfg.isEndSpikesEnabled() || cfg.isEndCitiesEnabled()));
        sender.sendMessage(statusLine("Eye of Ender / Slime",          cfg.isEyeOfEnderEnabled() || cfg.isSlimeChunkObfuscationEnabled()));
        sender.sendMessage(statusLine("Audit Log (TSV)",               plugin.getDatabaseManager() != null));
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
                String label = e.getKey().replace('_', ' ').trim().toLowerCase(Locale.ROOT);
                label = label.isEmpty() ? "Unknown" : Character.toUpperCase(label.charAt(0)) + label.substring(1);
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
        sender.sendMessage(msg(Component.text("Version:  " + plugin.getPluginMeta().getVersion() + " (Sunrise Edition)", NamedTextColor.WHITE)));
        sender.sendMessage(msg(Component.text("Platform: " + PlatformUtil.name(), NamedTextColor.WHITE)));
        if (uc != null && !uc.isUpToDate() && uc.getLatestVersion() != null) {
            sender.sendMessage(msg(Component.text("Update:   v" + uc.getLatestVersion() + " available (" + uc.getProjectUrl() + ")", NamedTextColor.YELLOW)));
        }
        sender.sendMessage(Component.empty());
    }

    private void handleHelp(CommandSender sender) {
        sender.sendMessage(Component.empty());
        sender.sendMessage(msg(Component.text("━━ AntiSeedCracker Commands ━━", NamedTextColor.GOLD)));
        if (sender.hasPermission(PERM_VERIFY)) {
            sender.sendMessage(helpLine("/asc verify",                       "Run live <5ms runtime self-tests on every layer"));
        }
        if (sender.hasPermission(PERM_REPORT)) {
            sender.sendMessage(helpLine("/asc report",                       "Export sanitized HTML + JSON bundle for GitHub issues"));
        }
        if (sender.hasPermission(PERM_INSPECT)) {
            sender.sendMessage(helpLine("/asc inspect <player>",             "View explainable Recon 2.0 behavioral breakdown"));
        }
        if (sender.hasPermission(PERM_STATUS)) {
            sender.sendMessage(helpLine("/asc audit",                        "Audit spigot.yml, Paper 26.1-26.4.1, bedrock & level-seed"));
            sender.sendMessage(helpLine("/asc generate-salts [paper|spigot]", "Print SecureRandom structure salts for new worlds"));
            sender.sendMessage(helpLine("/asc status",                       "Show active protection layers"));
            sender.sendMessage(helpLine("/asc stats",                        "Show audit log event totals"));
            sender.sendMessage(helpLine("/asc logs [limit]",                 "Show 1-50 most recent audit events"));
            sender.sendMessage(helpLine("/asc info",                         "Show version and platform"));
        }
        if (sender.hasPermission(PERM_MANAGE)) {
            sender.sendMessage(helpLine("/asc reload",                       "Reload config and restart listeners"));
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
