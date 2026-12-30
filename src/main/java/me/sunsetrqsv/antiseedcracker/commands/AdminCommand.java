package me.sunsetrqsv.antiseedcracker.commands;

import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;
import me.sunsetrqsv.antiseedcracker.audit.BedrockDatapackGenerator;
import me.sunsetrqsv.antiseedcracker.audit.WorldConfigAuditor;
import me.sunsetrqsv.antiseedcracker.database.DatabaseManager;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor.PlayerInspectSnapshot;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor.ReconEvaluation;
import me.sunsetrqsv.antiseedcracker.report.DiagnosticReportGenerator;
import me.sunsetrqsv.antiseedcracker.report.DiagnosticReportGenerator.GeneratedBundle;
import me.sunsetrqsv.antiseedcracker.report.DiagnosticReportGenerator.ReportSnapshot;
import me.sunsetrqsv.antiseedcracker.scheduler.FoliaSchedulerUtil;
import me.sunsetrqsv.antiseedcracker.ui.ChatTheme;
import me.sunsetrqsv.antiseedcracker.util.PlatformUtil;
import me.sunsetrqsv.antiseedcracker.util.UpdateChecker;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier.CheckResult;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier.VerificationReport;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.World;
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

    private static final String MODRINTH_URL = "https://modrinth.com/project/gQUW81Bf";
    private static final String GITHUB_URL   = "https://github.com/SunsetRQ7/AntiSeedCracker";

    private static final long VERIFY_COOLDOWN_MS = 2_000L;

    private static final DateTimeFormatter TIME_FMT =
            DateTimeFormatter.ofPattern("MM-dd HH:mm:ss").withZone(ZoneOffset.UTC);

    private static final List<String> STATUS_SUBCOMMANDS =
            List.of("audit", "generate-salts", "status", "stats", "logs", "info", "help");
    private static final List<String> MANAGE_SUBCOMMANDS =
            List.of("reload", "toggle", "generate-bedrock-datapack");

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
        m.put("antiesp",         new ToggleSpec("anti_esp.enabled", true));
        m.put("antiespequip",    new ToggleSpec("anti_esp.obfuscate_equipment", true));
        m.put("antiespitems",    new ToggleSpec("anti_esp.scrub_dropped_items", true));
        m.put("antiesploot",     new ToggleSpec("anti_esp.strip_block_entity_loot_seed", true));
        m.put("antiespattrs",    new ToggleSpec("anti_esp.mask_other_player_attributes", true));
        m.put("antiesphealth",   new ToggleSpec("anti_esp.mask_other_player_health", true));
        m.put("antiespeffects",  new ToggleSpec("anti_esp.scrub_potion_effects", true));
        m.put("antiespmeta",     new ToggleSpec("anti_esp.scrub_absorption_and_air", true));
        m.put("antiespcount",    new ToggleSpec("anti_esp.sanitize_equipment_count", true));
        m.put("antiespelytra",   new ToggleSpec("anti_esp.preserve_elytra_damage", true));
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
                ChatTheme.send(sender, Component.translatable("command.unknown.command", NamedTextColor.RED));
            } else {
                ChatTheme.send(sender, ChatTheme.errorWithHint("You do not have permission to use this command.", null));
            }
            return true;
        }
        if (args.length == 0) {
            handleHelp(sender);
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "verify"                    -> runIfPermitted(sender, PERM_VERIFY, () -> handleVerify(sender));
            case "report"                    -> runIfPermitted(sender, PERM_REPORT, () -> handleReport(sender));
            case "inspect"                   -> runIfPermitted(sender, PERM_INSPECT, () -> handleInspect(sender, args));
            case "audit"                     -> runIfPermitted(sender, PERM_STATUS, () -> handleAudit(sender));
            case "generate-salts"            -> runIfPermitted(sender, PERM_STATUS, () -> handleGenerateSalts(sender, args));
            case "generate-bedrock-datapack" -> runIfPermitted(sender, PERM_MANAGE, () -> handleGenerateBedrockDatapack(sender, args));
            case "reload"                    -> runIfPermitted(sender, PERM_MANAGE, () -> handleReload(sender));
            case "toggle"                    -> runIfPermitted(sender, PERM_MANAGE, () -> handleToggle(sender, args));
            case "status"                    -> runIfPermitted(sender, PERM_STATUS, () -> handleStatus(sender));
            case "stats"                     -> runIfPermitted(sender, PERM_STATUS, () -> handleStats(sender));
            case "logs"                      -> runIfPermitted(sender, PERM_STATUS, () -> handleLogs(sender, args));
            case "info"                      -> runIfPermitted(sender, PERM_STATUS, () -> handleInfo(sender));
            case "help"                      -> handleHelp(sender);
            default                          -> ChatTheme.send(sender, ChatTheme.errorWithHint("Unknown subcommand '" + sub + "'.", "/asc help"));
        }
        return true;
    }

    private void runIfPermitted(CommandSender sender, String permission, Runnable action) {
        if (!sender.hasPermission(permission)) {
            if (sender instanceof Player && plugin.getPluginConfig().isStealthMode()) {
                ChatTheme.send(sender, Component.translatable("command.unknown.command", NamedTextColor.RED));
            } else {
                ChatTheme.send(sender, ChatTheme.errorWithHint("Missing permission: " + permission, "/asc help"));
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
        if (args.length == 2 && args[0].equalsIgnoreCase("generate-bedrock-datapack") && sender.hasPermission(PERM_MANAGE)) {
            String partial = args[1].toLowerCase(Locale.ROOT);
            return Bukkit.getWorlds().stream()
                    .map(World::getName)
                    .filter(n -> n.toLowerCase(Locale.ROOT).startsWith(partial))
                    .toList();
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
                ChatTheme.send(sender, ChatTheme.warnLine("Please wait 2s before running /asc verify again."));
                return;
            }
            lastVerifyMs.put(player.getUniqueId(), now);
            if (lastVerifyMs.size() > 256) {
                lastVerifyMs.entrySet().removeIf(e -> now - e.getValue() >= VERIFY_COOLDOWN_MS);
            }
        }

        VerificationReport report = plugin.getApi() != null
                ? plugin.getApi().verifyProtections()
                : ProtectionVerifier.verifyLive(plugin);
        double totalMs = report.totalDurationMicros() / 1000.0;
        boolean isPlayer = ChatTheme.isPlayer(sender);

        ChatTheme.send(sender, Component.empty());
        ChatTheme.send(sender, ChatTheme.header(sender, "Verify",
                String.format(Locale.ROOT, "%d/%d PASS · %.2fms", report.activePassed(), report.activeTotal(), totalMs)));

        for (CheckResult c : report.checks()) {
            if (isPlayer) {
                // Compact <=300px single-line player row with rich hover tooltip.
                Component hover = Component.empty()
                        .append(Component.text(c.label(), ChatTheme.BRAND, TextDecoration.BOLD))
                        .append(Component.newline())
                        .append(Component.text("Evidence: ", ChatTheme.MUTED))
                        .append(Component.text(c.evidenceSource().name() + " (" + c.durationMicros() + "µs)", ChatTheme.TEXT))
                        .append(Component.newline())
                        .append(Component.text(c.summary(), ChatTheme.TEXT));
                ChatTheme.send(sender, Component.text("  ")
                        .append(ChatTheme.statusBadge(c.status()))
                        .append(Component.text(" " + c.label() + " ", ChatTheme.TEXT))
                        .append(Component.text(c.durationMicros() + "µs", ChatTheme.MUTED))
                        .hoverEvent(HoverEvent.showText(hover)));
            } else {
                ChatTheme.send(sender, Component.text("  ")
                        .append(ChatTheme.statusBadge(c.status()))
                        .append(Component.text(" " + c.label() + " (" + c.durationMicros() + "µs): ", ChatTheme.TEXT))
                        .append(Component.text(c.summary(), ChatTheme.MUTED)));
            }
        }

        if (isPlayer) {
            ChatTheme.send(sender, Component.text("  Hover any row for details  ", ChatTheme.MUTED)
                    .append(ChatTheme.runButton("Export Report", "/asc report",
                            "Generate sanitized HTML + JSON bundle", ChatTheme.BRAND))
                    .append(Component.text(" ", ChatTheme.MUTED))
                    .append(ChatTheme.runButton("Audit", "/asc audit",
                            "Audit Paper & worldgen configs", ChatTheme.NATIVE)));
        }
        ChatTheme.send(sender, Component.empty());
    }

    private void handleReport(CommandSender sender) {
        DiagnosticReportGenerator gen = plugin.getDiagnosticReportGenerator();
        boolean isConsole = !(sender instanceof Player);
        UUID senderId = sender instanceof Player p ? p.getUniqueId() : null;

        long waitSec = gen.checkCooldownRemainingSeconds(senderId, isConsole);
        if (waitSec > 0L) {
            ChatTheme.send(sender, ChatTheme.warnLine("Report cooldown active (" + waitSec + "s remaining)."));
            return;
        }
        if (!gen.tryAcquireSlot(senderId, isConsole)) {
            ChatTheme.send(sender, ChatTheme.warnLine("A diagnostic report is already being generated."));
            return;
        }

        try {
            VerificationReport verification = ProtectionVerifier.verifyLive(plugin);
            ReportSnapshot baseSnapshot = DiagnosticReportGenerator.captureSnapshot(plugin, verification);
            DatabaseManager db = plugin.getDatabaseManager();
            Path reportsDir = plugin.getDataFolder().toPath().resolve("reports");

            ChatTheme.send(sender, ChatTheme.infoLine("Generating sanitized HTML + JSON report..."));
            FoliaSchedulerUtil.runAsync(plugin, () -> {
                try {
                    ReportSnapshot enriched = DiagnosticReportGenerator.enrichWithDatabaseStats(baseSnapshot, db);
                    GeneratedBundle bundle = DiagnosticReportGenerator.writeBundle(reportsDir, enriched);
                    Runnable reply = () -> {
                        ChatTheme.send(sender, ChatTheme.successLine("Diagnostic report ready (ID: " + bundle.reportId() + ")"));
                        ChatTheme.send(sender, Component.text("  JSON ", ChatTheme.MUTED)
                                .append(Component.text(bundle.relativeJsonPath() + " (" + bundle.jsonBytes() + " B) ", ChatTheme.TEXT))
                                .append(ChatTheme.copyButton("Copy", bundle.relativeJsonPath(),
                                        "Copy relative JSON path", ChatTheme.BRAND)));
                        ChatTheme.send(sender, Component.text("  HTML ", ChatTheme.MUTED)
                                .append(Component.text(bundle.relativeHtmlPath() + " (" + bundle.htmlBytes() + " B) ", ChatTheme.TEXT))
                                .append(ChatTheme.copyButton("Copy", bundle.relativeHtmlPath(),
                                        "Copy relative HTML path", ChatTheme.BRAND)));
                        ChatTheme.send(sender, Component.text("  Seeds, secret.key, IPs, paths & PII strictly excluded.", ChatTheme.MUTED));
                    };
                    deliverToSender(sender, reply);
                } catch (Exception e) {
                    plugin.getLogger().warning("Report generation failed: " + e.getMessage());
                    deliverToSender(sender, () -> ChatTheme.send(sender, 
                            ChatTheme.errorWithHint("Report generation failed. Check server console.", "/asc verify")));
                } finally {
                    gen.releaseSlot();
                }
            });
        } catch (Throwable t) {
            gen.releaseSlot();
            plugin.getLogger().warning("Could not start report generation: " + t.getMessage());
            ChatTheme.send(sender, ChatTheme.errorWithHint("Report generation failed to start.", "/asc verify"));
        }
    }

    private void handleGenerateBedrockDatapack(CommandSender sender, String[] args) {
        String worldName;
        if (args.length >= 2) {
            worldName = args[1];
        } else if (!Bukkit.getWorlds().isEmpty()) {
            worldName = Bukkit.getWorlds().get(0).getName();
        } else {
            worldName = "world";
        }
        World world = Bukkit.getWorld(worldName);
        Path worldDir = (world != null)
                ? world.getWorldFolder().toPath()
                : plugin.resolveServerRoot().toPath().resolve(worldName);

        ChatTheme.send(sender, ChatTheme.infoLine("Generating cryptographic bedrock datapack for '" + worldName + "'..."));
        FoliaSchedulerUtil.runAsync(plugin, () -> {
            try {
                BedrockDatapackGenerator.GenerationResult res = BedrockDatapackGenerator.generateForWorld(worldDir);
                String relPath = worldName + "/datapacks/" + BedrockDatapackGenerator.DEFAULT_FILENAME;
                deliverToSender(sender, () -> {
                    ChatTheme.send(sender, ChatTheme.successLine("Bedrock hardening datapack generated."));
                    ChatTheme.send(sender, Component.text("  File: ", ChatTheme.MUTED)
                            .append(Component.text(relPath + " ", ChatTheme.TEXT))
                            .append(ChatTheme.copyButton("Copy", relPath, "Copy datapack path", ChatTheme.BRAND)));
                    ChatTheme.send(sender, Component.text("  Overworld salt: ", ChatTheme.MUTED)
                            .append(Component.text(res.overworldRandomName(), ChatTheme.BRAND)));
                    ChatTheme.send(sender, ChatTheme.warnLine("Restart the server to activate on newly generated chunks."));
                });
            } catch (Exception e) {
                plugin.getLogger().warning("Bedrock datapack generation failed: " + e.getMessage());
                deliverToSender(sender, () -> ChatTheme.send(sender, 
                        ChatTheme.errorWithHint("Failed to generate bedrock datapack: " + e.getMessage(), "/asc audit")));
            }
        });
    }

    private void handleInspect(CommandSender sender, String[] args) {
        if (args.length < 2) {
            ChatTheme.send(sender, ChatTheme.errorWithHint("Usage: /asc inspect <PlayerName>", "/asc inspect "));
            return;
        }
        StructureReconMonitor monitor = plugin.getStructureReconMonitor();
        if (monitor == null) {
            ChatTheme.send(sender, ChatTheme.errorWithHint("Structure Recon Monitor is disabled.", "/asc toggle recon true"));
            return;
        }

        String targetName = args[1];
        Player onlineTarget = Bukkit.getPlayerExact(targetName);
        UUID targetUuid = onlineTarget != null ? onlineTarget.getUniqueId() : null;
        PlayerInspectSnapshot snap = monitor.inspectPlayer(targetUuid, targetName);

        if (snap == null) {
            ChatTheme.send(sender, ChatTheme.infoLine(
                    "No Recon telemetry recorded for '" + targetName + "' in the active window."));
            return;
        }

        ReconEvaluation ev = snap.evaluation();
        TextColor tierColor = switch (ev.tier()) {
            case NORMAL     -> ChatTheme.PASS;
            case ELEVATED   -> ChatTheme.WARN;
            case SUSPICIOUS -> ChatTheme.FAIL;
        };

        var qp = snap.quantumProfile();
        TextColor confColor = switch (qp.confidenceBand()) {
            case LOW      -> ChatTheme.PASS;
            case MEDIUM   -> ChatTheme.NATIVE;
            case HIGH     -> ChatTheme.WARN;
            case CRITICAL -> ChatTheme.FAIL;
        };

        ChatTheme.send(sender, Component.empty());
        ChatTheme.send(sender, ChatTheme.header(sender, "Recon", snap.playerName() + (snap.online() ? " (online)" : " (offline)")));
        ChatTheme.send(sender, Component.text("  Verdict    ", ChatTheme.MUTED)
                .append(Component.text("[" + qp.confidenceBand().name() + "] ", confColor, TextDecoration.BOLD))
                .append(Component.text(ev.tier().name(), tierColor, TextDecoration.BOLD))
                .append(Component.text(String.format(Locale.ROOT,
                        " · %.1f/100 · Alerts: %d", ev.score(), snap.totalAlerts()), ChatTheme.TEXT)));
        ChatTheme.send(sender, Component.text("  Summary    ", ChatTheme.MUTED)
                .append(Component.text(qp.narrative(), ChatTheme.TEXT)));
        ChatTheme.send(sender, Component.text("  Next Step  ", ChatTheme.MUTED)
                .append(Component.text(qp.recommendedAction(), ChatTheme.BRAND)));
        String alphaStr = Double.isNaN(qp.taMsdAlpha()) ? "n/a" : String.format(Locale.ROOT, "%.2f", qp.taMsdAlpha());
        ChatTheme.send(sender, Component.text("  Physics    ", ChatTheme.MUTED)
                .append(Component.text(String.format(Locale.ROOT,
                        "η₂=%.2f · QJSD=%.2f · σ=%.2f · α=%s · c₁=%.2f · interacts=%d%s",
                        qp.renyiH2Normalized(), qp.qjsdTopology(), qp.schnakenbergSigmaStep(),
                        alphaStr, qp.vacfLag1(), qp.structureInteractions(),
                        qp.touchAndGoSignature() ? " [TOUCH-AND-GO]" : ""), ChatTheme.TEXT)));
        ChatTheme.send(sender, Component.text("  Entropy    ", ChatTheme.MUTED)
                .append(Component.text(String.format(Locale.ROOT,
                        "B_lift=%.0f/40 · B_reg=%.0f/32 · D=%d (%s) · %.2f/min",
                        ev.liftableBits(), ev.regularBits(), ev.distinctTypes(),
                        ev.canonicalTypes().isEmpty() ? "none" : String.join(", ", ev.canonicalTypes()),
                        ev.ratePerMin()), ChatTheme.MUTED)));
        ChatTheme.send(sender, Component.empty());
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

        List<String> lines = usePaperFormat
                ? WorldConfigAuditor.generateRandomPaper264Salts()
                : WorldConfigAuditor.generateRandomSpigotSalts();
        String yamlPayload = usePaperFormat
                ? String.join("\n", lines)
                : "world-settings:\n  default:\n" + String.join("\n", lines);

        ChatTheme.send(sender, Component.empty());
        ChatTheme.send(sender, ChatTheme.header(sender, "Salts", usePaperFormat ? "Paper 26.4+" : "spigot.yml"));
        if (ChatTheme.isPlayer(sender)) {
            ChatTheme.send(sender, Component.text("  " + lines.size() + " SecureRandom structure salts ready  ", ChatTheme.TEXT)
                    .append(ChatTheme.copyButton("⧉ Copy YAML", yamlPayload,
                            "Click to copy the full YAML block to your clipboard", ChatTheme.BRAND)));
            ChatTheme.send(sender, Component.text("  Switch format: ", ChatTheme.MUTED)
                    .append(ChatTheme.runButton("Paper", "/asc generate-salts paper", "Generate Paper 26.4+ YAML", ChatTheme.NATIVE))
                    .append(Component.text(" ", ChatTheme.MUTED))
                    .append(ChatTheme.runButton("Spigot", "/asc generate-salts spigot", "Generate legacy spigot.yml", ChatTheme.MUTED)));
        } else {
            if (!usePaperFormat) {
                ChatTheme.send(sender, Component.text("world-settings:\n  default:", ChatTheme.MUTED));
            }
            for (String line : lines) {
                ChatTheme.send(sender, Component.text(line, ChatTheme.TEXT));
            }
        }
        ChatTheme.send(sender, ChatTheme.warnLine("Apply BEFORE world creation — never change salts on an existing world."));
        ChatTheme.send(sender, Component.empty());
    }

    private void handleAudit(CommandSender sender) {
        var root = plugin.resolveServerRoot();
        if (sender instanceof Player player) {
            ChatTheme.send(sender, ChatTheme.infoLine("Running worldgen & config security audit..."));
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
        ChatTheme.send(sender, Component.empty());
        ChatTheme.send(sender, ChatTheme.header(sender, "Audit", "Grade " + report.grade()));
        ChatTheme.send(sender, Component.text("  Posture Grade ", ChatTheme.MUTED)
                .append(ChatTheme.gradeBadge(report.grade())));
        boolean hasCritical = !report.paperStructureSeedsRandom() && !report.exposedSpigotSalts().isEmpty()
                || report.paperDualRandomBugRisk()
                || report.paperSanitizerBypassRisk()
                || !report.paperAntiXrayEnabled();
        ChatTheme.send(sender, Component.text(hasCritical
                ? "  Priority: ACTION REQUIRED (fixes real worldgen leaks)"
                : "  Priority: HEALTHY (only optional hardening remains)",
                hasCritical ? ChatTheme.WARN : ChatTheme.PASS));
        if (report.paperItemObfuscationEnabled() && plugin.getPluginConfig().isAntiEspEnabled()
                && plugin.getPluginConfig().isAntiEspObfuscateEquipment()) {
            ChatTheme.send(sender, ChatTheme.warnLine(
                    "Overlap: Paper enable-item-obfuscation and ASC anti_esp.obfuscate_equipment are both ON."));
        }

        if (report.paperStructureSeedsRandom()) {
            ChatTheme.send(sender, statusLine("Paper structure-seeds (21/21)", true));
        } else if (report.spigotFound()) {
            ChatTheme.send(sender, Component.text("  spigot.yml salts ", ChatTheme.MUTED)
                    .append(Component.text(report.randomizedSpigotSalts() + "/" + report.totalSpigotSalts(),
                            report.exposedSpigotSalts().isEmpty() ? ChatTheme.PASS : ChatTheme.WARN)));
        }

        if (report.paperDefaultsFound()) {
            ChatTheme.send(sender, statusLine("Paper feature-seeds random", report.paperFeatureSeedsRandom()));
            if (report.featureSeedsVerifiedInWorld()) {
                ChatTheme.send(sender, Component.text("  Per-dimension features ", ChatTheme.MUTED)
                        .append(Component.text(report.featureSeedsInWorldCount() + " generated", ChatTheme.PASS)));
            }
            ChatTheme.send(sender, Component.text("  Paper anti-xray ", ChatTheme.MUTED)
                    .append(report.paperAntiXrayEnabled()
                            ? Component.text("● ON (mode " + report.paperAntiXrayEngineMode() + ")", ChatTheme.PASS)
                            : Component.text("○ OFF", ChatTheme.FAIL)));
            if (report.paperSanitizerBypassRisk()) {
                ChatTheme.send(sender, ChatTheme.errorWithHint("paper-global.yml dont-sanitize is non-empty.", null));
            }
            if (report.paperLodestoneUnobfuscated()) {
                ChatTheme.send(sender, ChatTheme.warnLine("lodestone_tracker excluded from Paper item obfuscation."));
            }
        }

        if (report.bedrockDatapackDetected()) {
            ChatTheme.send(sender, statusLine("Bedrock hardening datapack", true));
        } else {
            Component line = Component.empty()
                    .append(Component.text("  Bedrock datapack ", ChatTheme.MUTED))
                    .append(Component.text("○ None ", ChatTheme.WARN));
            if (ChatTheme.isPlayer(sender) && sender.hasPermission(PERM_MANAGE)) {
                line = line.append(ChatTheme.runButton("Generate", "/asc generate-bedrock-datapack",
                        "Generate per-server bedrock randomizer datapack", ChatTheme.BRAND));
            }
            ChatTheme.send(sender, line);
        }

        if (report.exposedPaperSlimeSeed()) {
            ChatTheme.send(sender, ChatTheme.warnLine("Paper slime-chunk-seed is still vanilla default 987234911."));
        }
        if (report.weakStringLevelSeed()) {
            ChatTheme.send(sender, ChatTheme.warnLine("server.properties level-seed is low-entropy."));
        }
        if (report.paperDualRandomBugRisk()) {
            ChatTheme.send(sender, ChatTheme.errorWithHint(
                    "Paper #14587 hit: 0 feature-seeds generated on disk.", "/asc generate-salts paper"));
        }
        ChatTheme.send(sender, Component.empty());
    }

    private void handleLogs(CommandSender sender, String[] args) {
        DatabaseManager db = plugin.getDatabaseManager();
        if (db == null) {
            ChatTheme.send(sender, ChatTheme.errorWithHint("Audit log is disabled.", "/asc toggle database true"));
            return;
        }
        int limit = 10;
        if (args.length >= 2) {
            try {
                limit = Math.max(1, Math.min(50, Integer.parseInt(args[1])));
            } catch (NumberFormatException e) {
                ChatTheme.send(sender, ChatTheme.errorWithHint("Limit must be 1–50.", "/asc logs 10"));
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
        ChatTheme.send(sender, Component.empty());
        ChatTheme.send(sender, ChatTheme.header(sender, "Logs", records.size() + " recent"));
        if (records.isEmpty()) {
            ChatTheme.send(sender, ChatTheme.infoLine("No events recorded yet."));
        } else {
            for (DatabaseManager.AuditRecord r : records) {
                String ts = r.timestampMs() > 0 ? TIME_FMT.format(Instant.ofEpochMilli(r.timestampMs())) : "--";
                ChatTheme.send(sender, Component.text("  [" + ts + "] ", ChatTheme.MUTED)
                        .append(Component.text(r.eventType(), ChatTheme.BRAND))
                        .append(Component.text(" " + r.playerName() + ": ", ChatTheme.TEXT))
                        .append(Component.text(r.detail(), ChatTheme.MUTED)));
            }
        }
        ChatTheme.send(sender, Component.empty());
    }

    private void handleReload(CommandSender sender) {
        try {
            if (plugin.reload()) {
                ChatTheme.send(sender, ChatTheme.successLine("Configuration reloaded and listeners restarted."));
            } else {
                ChatTheme.send(sender, ChatTheme.errorWithHint(
                        "Reload refused: invalid YAML in config.yml. Keeping active config.", "/asc status"));
            }
        } catch (Exception e) {
            ChatTheme.send(sender, ChatTheme.errorWithHint("Reload failed: " + e.getMessage(), "/asc status"));
            plugin.getLogger().severe("Reload exception: " + e.getMessage());
        }
    }

    private void handleToggle(CommandSender sender, String[] args) {
        if (args.length < 2) {
            ChatTheme.send(sender, ChatTheme.errorWithHint("Usage: /asc toggle <feature> [true|false]", "/asc toggle "));
            ChatTheme.send(sender, Component.text("  Features: " + String.join(", ", TOGGLE_SPECS.keySet()), ChatTheme.MUTED));
            return;
        }
        String feature = args[1].toLowerCase(Locale.ROOT);
        ToggleSpec spec = TOGGLE_SPECS.get(feature);
        if (spec == null) {
            ChatTheme.send(sender, ChatTheme.errorWithHint("Unknown feature '" + feature + "'.", "/asc toggle "));
            return;
        }

        boolean newValue;
        if (args.length >= 3) {
            if (!args[2].equalsIgnoreCase("true") && !args[2].equalsIgnoreCase("false")) {
                ChatTheme.send(sender, ChatTheme.errorWithHint("Value must be 'true' or 'false'.", "/asc toggle " + feature + " true"));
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
                ChatTheme.send(sender, ChatTheme.errorWithHint(
                        "config.yml updated, but live reload refused due to invalid YAML.", "/asc reload"));
                return;
            }
            ChatTheme.send(sender, Component.empty()
                    .append(ChatTheme.prefix())
                    .append(Component.text(feature + " ", ChatTheme.TEXT))
                    .append(ChatTheme.boolBadge(newValue)));
        } catch (Exception e) {
            plugin.getLogger().warning("Toggle reload failed: " + e.getMessage());
            ChatTheme.send(sender, ChatTheme.errorWithHint("config.yml updated, but live reload failed.", "/asc reload"));
        }
    }

    private void handleStatus(CommandSender sender) {
        var cfg = plugin.getPluginConfig();
        long espCount = plugin.getAntiEspInterceptor() != null ? plugin.getAntiEspInterceptor().getScrubbedPacketCount() : 0L;
        boolean coreProtected = cfg.isStealthMode() && cfg.isAntiEspEnabled()
                && (cfg.isInterceptLogin() || cfg.isInterceptRespawn())
                && cfg.isEnchantmentRngEnabled() && cfg.isLootRngEnabled();
        String espDetail = (cfg.isAntiEspQuantizedHealth() ? " [Quantized+Effects" : " [Fixed+Effects")
                + (espCount > 0 ? ", " + espCount + " scrubbed]" : "]");
        ChatTheme.send(sender, Component.empty());
        ChatTheme.send(sender, ChatTheme.header(sender, "Status", "v" + PlatformUtil.getPluginVersion(plugin)));
        ChatTheme.send(sender, Component.text("  Posture ", ChatTheme.MUTED)
                .append(coreProtected
                        ? Component.text("● PROTECTED", ChatTheme.PASS, TextDecoration.BOLD)
                        : Component.text("▲ PARTIAL", ChatTheme.WARN, TextDecoration.BOLD))
                .append(Component.text(plugin.getSeedManager().isHkdfSha512Active()
                        ? " · HKDF-SHA512 + SHA3-256" : " · SHA3-256", ChatTheme.MUTED)));
        ChatTheme.send(sender, statusLine("Stealth Mode",                  cfg.isStealthMode()));
        ChatTheme.send(sender, statusLine("Login / Respawn Spoof",         cfg.isInterceptLogin() || cfg.isInterceptRespawn()));
        ChatTheme.send(sender, statusLine("Dedicated Anti-ESP v2.0",       cfg.isAntiEspEnabled(), espDetail));
        ChatTheme.send(sender, statusLine("Global Sound / Thunder Shield", cfg.isSpoofGlobalSounds() || cfg.isSpoofDistantThunder()));
        ChatTheme.send(sender, statusLine("Enchant RNG + Netty Mask",      cfg.isEnchantmentRngEnabled() && cfg.isMaskEnchantWindowProperty()));
        ChatTheme.send(sender, statusLine("Loot-Order RNG Shuffle",        cfg.isLootRngEnabled()));
        ChatTheme.send(sender, statusLine("Map Scrub (8-Channel)",         cfg.isTreasureMapProtectionEnabled()));
        ChatTheme.send(sender, statusLine("Structure Recon Monitor v4.0 (Quantum)",  cfg.isStructureReconMonitorEnabled()));
        ChatTheme.send(sender, statusLine("Command Probing Monitor",       cfg.isCommandProbingMonitorEnabled()));
        ChatTheme.send(sender, statusLine("/locate Spoof",                 cfg.isSpoofLocateEnabled()));
        ChatTheme.send(sender, statusLine("End Spikes / End Cities",       cfg.isEndSpikesEnabled() || cfg.isEndCitiesEnabled()));
        ChatTheme.send(sender, statusLine("Eye of Ender / Slime",          cfg.isEyeOfEnderEnabled() || cfg.isSlimeChunkObfuscationEnabled()));
        ChatTheme.send(sender, statusLine("Audit Log (TSV)",               plugin.getDatabaseManager() != null));
        ChatTheme.send(sender, Component.empty());
    }

    private void handleStats(CommandSender sender) {
        DatabaseManager db = plugin.getDatabaseManager();
        if (db == null) {
            ChatTheme.send(sender, ChatTheme.errorWithHint("Audit log is disabled.", "/asc toggle database true"));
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
        ChatTheme.send(sender, Component.empty());
        ChatTheme.send(sender, ChatTheme.header(sender, "Stats", null));
        if (stats.isEmpty()) {
            ChatTheme.send(sender, ChatTheme.infoLine("No events recorded yet."));
        } else {
            for (Map.Entry<String, Long> e : stats.entrySet()) {
                String label = e.getKey().replace('_', ' ').trim().toLowerCase(Locale.ROOT);
                label = label.isEmpty() ? "Unknown" : Character.toUpperCase(label.charAt(0)) + label.substring(1);
                ChatTheme.send(sender, Component.text("  " + label + " ", ChatTheme.MUTED)
                        .append(Component.text(String.valueOf(e.getValue()), ChatTheme.BRAND, TextDecoration.BOLD)));
            }
        }
        ChatTheme.send(sender, Component.empty());
    }

    private void handleInfo(CommandSender sender) {
        UpdateChecker uc = plugin.getUpdateChecker();
        ChatTheme.send(sender, Component.empty());
        ChatTheme.send(sender, ChatTheme.header(sender, "Info", "v" + PlatformUtil.getPluginVersion(plugin)));
        ChatTheme.send(sender, Component.text("  Version  ", ChatTheme.MUTED)
                .append(Component.text("v" + PlatformUtil.getPluginVersion(plugin), ChatTheme.TEXT, TextDecoration.BOLD)));
        ChatTheme.send(sender, Component.text("  Platform ", ChatTheme.MUTED)
                .append(Component.text(PlatformUtil.name(), ChatTheme.TEXT)));
        ChatTheme.send(sender, Component.text("  Links    ", ChatTheme.MUTED)
                .append(ChatTheme.urlLink("Modrinth", MODRINTH_URL))
                .append(Component.text(" · ", ChatTheme.DIVIDER))
                .append(ChatTheme.urlLink("GitHub", GITHUB_URL)));
        if (uc != null && !uc.isUpToDate() && uc.getLatestVersion() != null) {
            ChatTheme.send(sender, Component.text("  Update   ", ChatTheme.MUTED)
                    .append(Component.text("v" + uc.getLatestVersion() + " available ", ChatTheme.WARN))
                    .append(ChatTheme.urlLink("Download", uc.getProjectUrl())));
        }
        ChatTheme.send(sender, Component.empty());
    }

    private void handleHelp(CommandSender sender) {
        ChatTheme.send(sender, Component.empty());
        ChatTheme.send(sender, ChatTheme.header(sender, "Commands", "v" + PlatformUtil.getPluginVersion(plugin)));
        if (sender.hasPermission(PERM_VERIFY)) {
            ChatTheme.send(sender, helpLine(sender, "/asc verify", true, "Run 9 live runtime probes (<5ms)"));
        }
        if (sender.hasPermission(PERM_REPORT)) {
            ChatTheme.send(sender, helpLine(sender, "/asc report", true, "Export sanitized HTML + JSON dashboard"));
        }
        if (sender.hasPermission(PERM_INSPECT)) {
            ChatTheme.send(sender, helpLine(sender, "/asc inspect <player>", false, "Inspect Recon 4.0 telemetry"));
        }
        if (sender.hasPermission(PERM_STATUS)) {
            ChatTheme.send(sender, helpLine(sender, "/asc audit", true, "Audit Paper, salts, bedrock & level-seed"));
            ChatTheme.send(sender, helpLine(sender, "/asc generate-salts [paper|spigot]", false, "Generate SecureRandom structure salts"));
            ChatTheme.send(sender, helpLine(sender, "/asc status", true, "Show active protection & Anti-ESP layers"));
            ChatTheme.send(sender, helpLine(sender, "/asc stats", true, "Show audit event totals"));
            ChatTheme.send(sender, helpLine(sender, "/asc logs [limit]", false, "Show 1–50 recent audit events"));
            ChatTheme.send(sender, helpLine(sender, "/asc info", true, "Show version, platform & project links"));
        }
        if (sender.hasPermission(PERM_MANAGE)) {
            ChatTheme.send(sender, helpLine(sender, "/asc generate-bedrock-datapack [world]", false, "Create bedrock randomizer datapack ZIP"));
            ChatTheme.send(sender, helpLine(sender, "/asc reload", true, "Reload config and restart listeners"));
            ChatTheme.send(sender, helpLine(sender, "/asc toggle <feature> [true|false]", false, "Toggle any protection layer live"));
        }
        ChatTheme.send(sender, Component.empty());
    }

    private static Component helpLine(CommandSender sender, String usage, boolean directRun, String description) {
        int argPos = usage.indexOf('<') > 0 ? usage.indexOf('<') : usage.indexOf('[');
        String baseCmd = (directRun || argPos <= 0) ? usage : usage.substring(0, argPos);
        Component cmdComp = Component.text("  " + usage, ChatTheme.BRAND);
        if (ChatTheme.isPlayer(sender)) {
            cmdComp = cmdComp
                    .clickEvent(directRun ? ClickEvent.runCommand(baseCmd.trim()) : ClickEvent.suggestCommand(baseCmd))
                    .hoverEvent(HoverEvent.showText(Component.text(
                            (directRun ? "Click to run " : "Click to fill ") + usage + "\n" + description, ChatTheme.TEXT)));
        }
        return cmdComp.append(Component.text(" · " + description, ChatTheme.MUTED));
    }

    private static Component statusLine(String label, boolean enabled) {
        return statusLine(label, enabled, "");
    }

    private static Component statusLine(String label, boolean enabled, String suffix) {
        return Component.text("  ")
                .append(ChatTheme.boolBadge(enabled))
                .append(Component.text(" " + label, ChatTheme.TEXT))
                .append(suffix == null || suffix.isEmpty()
                        ? Component.empty()
                        : Component.text(suffix, ChatTheme.MUTED));
    }
}
