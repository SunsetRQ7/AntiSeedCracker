package me.sunsetrqsv.antiseedcracker.report;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;
import me.sunsetrqsv.antiseedcracker.audit.WorldConfigAuditor;
import me.sunsetrqsv.antiseedcracker.database.DatabaseManager;
import me.sunsetrqsv.antiseedcracker.ui.AscTheme;
import me.sunsetrqsv.antiseedcracker.util.PlatformUtil;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier.CheckResult;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier.Status;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier.VerificationReport;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

/**
 * Privacy-sanitized, XSS-proof, rate-limited async diagnostic bundle generator ({@code /asc report}).
 *
 * <p>Security contract (allowlist-only DTO):
 * <ul>
 *   <li><b>Zero secret/PII leakage</b>: NEVER reads or emits world seeds, {@code hashedSeed},
 *       {@code secret.key}, server IP/port/hostname, OS username, absolute file paths, player
 *       names/UUIDs/IPs/coordinates, full plugin lists, or raw audit log lines.</li>
 *   <li><b>Zero-JS XSS-proof HTML</b>: Strict {@code Content-Security-Policy} meta tag blocking all
 *       scripts and network requests, mandatory HTML entity escaping, Unicode BiDi override/control
 *       stripping, and allowlisted CSS status classes.</li>
 *   <li><b>DoS &amp; Folia protection</b>: Single-flight {@link AtomicBoolean} lock, 60s global /
 *       120s per-sender cooldown, 128 KB JSON / 256 KB HTML caps, symlink rejection, atomic writes,
 *       and auto-rotation capping {@code reports/} at {@value #MAX_REPORT_BUNDLES} bundles.</li>
 * </ul>
 */
public final class DiagnosticReportGenerator {

    public static final int  MAX_JSON_BYTES         = 128 * 1024;
    public static final int  MAX_HTML_BYTES         = 256 * 1024;
    public static final int  MAX_REPORT_BUNDLES     = 10;
    public static final long GLOBAL_COOLDOWN_MS     = 60_000L;
    public static final long PER_SENDER_COOLDOWN_MS = 120_000L;
    public static final long CONSOLE_COOLDOWN_MS    = 10_000L;

    private static final Set<String> COMPAT_PLUGIN_ALLOWLIST = Set.of(
            "ViaVersion", "ViaBackwards", "ViaRewind",
            "Geyser-Spigot", "floodgate", "ProtocolLib"
    );

    private static final DateTimeFormatter FILE_TS_FMT =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final SecureRandom RANDOM = new SecureRandom();

    private final AtomicBoolean generating = new AtomicBoolean(false);
    private final AtomicLong lastGlobalMs = new AtomicLong(0L);
    private final Map<UUID, Long> lastSenderMs = new ConcurrentHashMap<>();

    public record ReportSnapshot(
            String reportId,
            String generatedAtUtc,
            String serverSoftware,
            String minecraftVersion,
            int javaMajor,
            boolean onlineMode,
            String playerCountBucket,
            String pluginVersion,
            boolean packetEventsInitialized,
            List<String> compatPlugins,
            VerificationReport verification,
            WorldConfigAuditor.AuditReport configAudit,
            Map<String, Long> eventCounters
    ) {}

    public record GeneratedBundle(
            String reportId,
            String relativeJsonPath,
            String relativeHtmlPath,
            int jsonBytes,
            int htmlBytes
    ) {}

    public long checkCooldownRemainingSeconds(UUID senderId, boolean isConsole) {
        long now = System.currentTimeMillis();
        long globalCooldown = isConsole ? CONSOLE_COOLDOWN_MS : GLOBAL_COOLDOWN_MS;
        long globalWait = (lastGlobalMs.get() + globalCooldown) - now;
        long senderWait = 0L;
        if (!isConsole && senderId != null) {
            Long prev = lastSenderMs.get(senderId);
            if (prev != null) {
                senderWait = (prev + PER_SENDER_COOLDOWN_MS) - now;
            }
        }
        long maxWait = Math.max(globalWait, senderWait);
        return maxWait > 0L ? (maxWait + 999L) / 1000L : 0L;
    }

    public boolean tryAcquireSlot(UUID senderId, boolean isConsole) {
        if (!generating.compareAndSet(false, true)) {
            return false;
        }
        long now = System.currentTimeMillis();
        lastGlobalMs.set(now);
        if (!isConsole && senderId != null) {
            lastSenderMs.put(senderId, now);
            if (lastSenderMs.size() > 256) {
                lastSenderMs.entrySet().removeIf(e -> now - e.getValue() >= PER_SENDER_COOLDOWN_MS);
            }
        }
        return true;
    }

    public void releaseSlot() {
        generating.set(false);
    }

    /** Captures an immutable, sanitized in-memory snapshot safe to pass to Folia's AsyncScheduler. */
    public static ReportSnapshot captureSnapshot(AntiSeedCrackerPlugin plugin, VerificationReport verification) {
        String reportId = randomHex8();
        String generatedUtc = Instant.now().truncatedTo(ChronoUnit.MINUTES).toString();

        List<String> detectedCompat = new ArrayList<>();
        for (String allowed : COMPAT_PLUGIN_ALLOWLIST) {
            Plugin p = Bukkit.getPluginManager().getPlugin(allowed);
            if (p != null && p.isEnabled()) {
                detectedCompat.add(sanitizeText(allowed, 32));
            }
        }
        detectedCompat.sort(String::compareTo);

        return new ReportSnapshot(
                reportId,
                generatedUtc,
                sanitizeText(PlatformUtil.name(), 32),
                sanitizeText(PlatformUtil.getMinecraftVersion(), 32),
                Runtime.version().feature(),
                Bukkit.getOnlineMode(),
                bucketPlayerCount(Bukkit.getOnlinePlayers().size()),
                sanitizeText(PlatformUtil.getPluginVersion(plugin), 32),
                plugin.isPacketEventsInitialized(),
                List.copyOf(detectedCompat),
                verification,
                plugin.getLastAuditReport(),
                Map.of()
        );
    }

    /**
     * Populates sanitized event-type counters from {@link DatabaseManager} on an async worker
     * thread so {@link #captureSnapshot} performs zero disk I/O on Paper/Folia region threads.
     */
    public static ReportSnapshot enrichWithDatabaseStats(ReportSnapshot snapshot, DatabaseManager db) {
        if (snapshot == null || db == null) return snapshot;
        Map<String, Long> counters = new LinkedHashMap<>();
        for (Map.Entry<String, Long> e : db.getStats().entrySet()) {
            String key = sanitizeText(e.getKey(), 48);
            if (!key.isEmpty()) {
                counters.merge(key, Math.max(0L, e.getValue()), Long::sum);
            }
        }
        return new ReportSnapshot(
                snapshot.reportId(),
                snapshot.generatedAtUtc(),
                snapshot.serverSoftware(),
                snapshot.minecraftVersion(),
                snapshot.javaMajor(),
                snapshot.onlineMode(),
                snapshot.playerCountBucket(),
                snapshot.pluginVersion(),
                snapshot.packetEventsInitialized(),
                snapshot.compatPlugins(),
                snapshot.verification(),
                snapshot.configAudit(),
                Map.copyOf(counters)
        );
    }

    /** Serializes and atomically writes the sanitized JSON + HTML report bundle with rotation. */
    public static GeneratedBundle writeBundle(Path reportsDir, ReportSnapshot snapshot) throws IOException {
        if (Files.exists(reportsDir) && Files.isSymbolicLink(reportsDir)) {
            throw new IOException("Refusing to write reports through a symbolic link.");
        }
        Files.createDirectories(reportsDir);
        Path realDir = reportsDir.toRealPath();

        String json = renderJson(snapshot);
        String html = renderHtml(snapshot);
        byte[] jsonBytes = json.getBytes(StandardCharsets.UTF_8);
        byte[] htmlBytes = html.getBytes(StandardCharsets.UTF_8);

        if (jsonBytes.length > MAX_JSON_BYTES) {
            throw new IOException("Sanitized JSON report exceeds " + MAX_JSON_BYTES + " bytes cap.");
        }
        if (htmlBytes.length > MAX_HTML_BYTES) {
            throw new IOException("Sanitized HTML report exceeds " + MAX_HTML_BYTES + " bytes cap.");
        }

        rotateOldBundles(realDir, MAX_REPORT_BUNDLES - 1);

        String stamp = FILE_TS_FMT.format(Instant.now());
        String baseName = "report-" + stamp + "-" + sanitizeHexId(snapshot.reportId());
        Path jsonTarget = safeResolve(realDir, baseName + ".json");
        Path htmlTarget = safeResolve(realDir, baseName + ".html");

        atomicWrite(realDir, jsonTarget, jsonBytes);
        try {
            atomicWrite(realDir, htmlTarget, htmlBytes);
        } catch (IOException e) {
            try {
                Files.deleteIfExists(jsonTarget);
            } catch (IOException ignored) { }
            throw e;
        }

        return new GeneratedBundle(
                snapshot.reportId(),
                "reports/" + baseName + ".json",
                "reports/" + baseName + ".html",
                jsonBytes.length,
                htmlBytes.length
        );
    }

    public static String renderJson(ReportSnapshot snap) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("schema_version", "1.0");
        root.put("generated_at_utc", sanitizeText(snap.generatedAtUtc(), 32));
        root.put("report_id", sanitizeHexId(snap.reportId()));
        root.put("redaction_profile", "strict_public_github");

        Map<String, Object> env = new LinkedHashMap<>();
        env.put("server_software", sanitizeText(snap.serverSoftware(), 32));
        env.put("minecraft_version", sanitizeText(snap.minecraftVersion(), 32));
        env.put("java_major", snap.javaMajor());
        env.put("online_mode", snap.onlineMode());
        env.put("player_count_bucket", sanitizeText(snap.playerCountBucket(), 16));
        root.put("environment", env);

        Map<String, Object> pluginMap = new LinkedHashMap<>();
        pluginMap.put("name", "AntiSeedCracker");
        pluginMap.put("version", sanitizeText(snap.pluginVersion(), 32));
        pluginMap.put("packetevents_initialized", snap.packetEventsInitialized());
        pluginMap.put("compat_plugins", snap.compatPlugins().stream()
                .map(s -> sanitizeText(s, 32)).toList());
        root.put("plugin", pluginMap);

        List<Map<String, Object>> checks = new ArrayList<>();
        if (snap.verification() != null) {
            for (CheckResult c : snap.verification().checks()) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", sanitizeText(c.id(), 48));
                item.put("label", sanitizeText(c.label(), 64));
                item.put("status", c.status().name());
                item.put("evidence_source", c.evidenceSource().name());
                item.put("duration_micros", c.durationMicros());
                item.put("summary", sanitizeText(c.summary(), 180));
                checks.add(item);
            }
        }
        root.put("verification_checks", checks);

        Map<String, Object> auditMap = new LinkedHashMap<>();
        WorldConfigAuditor.AuditReport a = snap.configAudit();
        if (a != null) {
            auditMap.put("grade", sanitizeText(a.grade(), 16));
            auditMap.put("structures_hardened", a.structuresHardened());
            auditMap.put("feature_seeds_random", a.paperFeatureSeedsRandom());
            auditMap.put("feature_seeds_in_world_count", a.featureSeedsInWorldCount());
            auditMap.put("paper_14587_dual_bug_risk", a.paperDualRandomBugRisk());
            auditMap.put("weak_level_seed", a.weakStringLevelSeed());
            auditMap.put("exposed_slime_seed", a.exposedPaperSlimeSeed());
            auditMap.put("anti_xray_enabled", a.paperAntiXrayEnabled());
            auditMap.put("item_obfuscation_enabled", a.paperItemObfuscationEnabled());
            auditMap.put("sanitizer_bypass_risk", a.paperSanitizerBypassRisk());
            auditMap.put("lodestone_unobfuscated", a.paperLodestoneUnobfuscated());
            auditMap.put("bedrock_datapack_detected", a.bedrockDatapackDetected());
        } else {
            auditMap.put("grade", "UNAUDITED");
        }
        root.put("config_audit", auditMap);
        root.put("event_counters", snap.eventCounters());

        return GSON.toJson(root);
    }

    public static String renderHtml(ReportSnapshot snap) {
        VerificationReport v = snap.verification();
        int passed = v != null ? v.activePassed() : 0;
        int total  = v != null ? v.activeTotal() : 0;
        int warns  = v != null ? v.warnings() : 0;
        int fails  = v != null ? v.failures() : 0;
        int optIns = v != null ? v.optIns() : 0;
        long totalMicros = v != null ? v.totalDurationMicros() : 0L;
        String totalMsFmt = String.format(Locale.ROOT, "%.2f ms", totalMicros / 1000.0);

        WorldConfigAuditor.AuditReport audit = snap.configAudit();
        String grade = audit != null ? sanitizeText(audit.grade(), 16) : "UNAUDITED";
        String gradeClass = switch (grade) {
            case "A+" -> "status-pass";
            case "A"  -> "status-native";
            case "B"  -> "status-warning";
            case "C", "D" -> "status-fail";
            default   -> "status-optin";
        };

        StringBuilder sb = new StringBuilder(8192);
        sb.append("<!doctype html>\n<html lang=\"en\">\n<head>\n")
          .append("  <meta charset=\"utf-8\">\n")
          .append("  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
          .append("  <meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; style-src 'unsafe-inline'; img-src data:; form-action 'none'; base-uri 'none';\">\n")
          .append("  <meta name=\"referrer\" content=\"no-referrer\">\n")
          .append("  <title>AntiSeedCracker Diagnostic Report</title>\n")
          .append("  <style>\n")
          .append("    :root{--bg:#0b0f14;--surface:#111722;--surface-2:#172030;--border:#233044;--text:").append(AscTheme.hex(AscTheme.TEXT))
          .append(";--muted:").append(AscTheme.hex(AscTheme.MUTED))
          .append(";--brand:").append(AscTheme.hex(AscTheme.BRAND))
          .append(";--pass-bg:#0d3320;--pass-fg:").append(AscTheme.hex(AscTheme.PASS))
          .append(";--native-bg:#0c2d42;--native-fg:").append(AscTheme.hex(AscTheme.NATIVE))
          .append(";--warn-bg:#3b2609;--warn-fg:").append(AscTheme.hex(AscTheme.WARN))
          .append(";--fail-bg:#3f1218;--fail-fg:").append(AscTheme.hex(AscTheme.FAIL))
          .append(";--opt-bg:#1e293b;--opt-fg:").append(AscTheme.hex(AscTheme.OPT_IN))
          .append(";--unv-bg:#2e1065;--unv-fg:").append(AscTheme.hex(AscTheme.UNVERIFIED)).append("}\n")
          .append("    @media (prefers-color-scheme:light){:root{--bg:#f8fafc;--surface:#ffffff;--surface-2:#f1f5f9;--border:#cbd5e1;--text:#0f172a;--muted:#475569;--brand:#0f766e;--pass-bg:#dcfce7;--pass-fg:#166534;--native-bg:#e0f2fe;--native-fg:#075985;--warn-bg:#fef3c7;--warn-fg:#92400e;--fail-bg:#fee2e2;--fail-fg:#991b1b;--opt-bg:#e2e8f0;--opt-fg:#334155;--unv-bg:#f3e8ff;--unv-fg:#6b21a8}}\n")
          .append("    *{box-sizing:border-box}\n")
          .append("    body{background:var(--bg);color:var(--text);font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif;margin:0;padding:24px 16px;line-height:1.5}\n")
          .append("    .wrap{max-width:980px;margin:0 auto;display:flex;flex-direction:column;gap:16px}\n")
          .append("    .card{background:var(--surface);border:1px solid var(--border);border-radius:14px;padding:20px 22px}\n")
          .append("    .hdr{display:flex;flex-wrap:wrap;justify-content:space-between;align-items:center;gap:12px;border-bottom:1px solid var(--border);padding-bottom:14px;margin-bottom:16px}\n")
          .append("    h1{font-size:20px;margin:0;letter-spacing:-.01em}\n")
          .append("    h2{font-size:14px;text-transform:uppercase;letter-spacing:.06em;color:var(--muted);margin:0 0 12px}\n")
          .append("    .brand{color:var(--brand);font-weight:800}\n")
          .append("    .pill{padding:4px 11px;border-radius:999px;font-weight:700;font-size:12px;display:inline-flex;align-items:center;gap:5px;white-space:nowrap}\n")
          .append("    .status-pass{background:var(--pass-bg);color:var(--pass-fg)}\n")
          .append("    .status-native{background:var(--native-bg);color:var(--native-fg)}\n")
          .append("    .status-warning{background:var(--warn-bg);color:var(--warn-fg)}\n")
          .append("    .status-fail{background:var(--fail-bg);color:var(--fail-fg)}\n")
          .append("    .status-optin{background:var(--opt-bg);color:var(--opt-fg)}\n")
          .append("    .status-unverified{background:var(--unv-bg);color:var(--unv-fg)}\n")
          .append("    .meta{color:var(--muted);font-size:13px;margin:0;display:flex;flex-wrap:wrap;gap:8px 14px}\n")
          .append("    .kpis{display:grid;grid-template-columns:repeat(auto-fit,minmax(170px,1fr));gap:12px}\n")
          .append("    .kpi{background:var(--surface-2);border:1px solid var(--border);border-radius:10px;padding:12px 14px}\n")
          .append("    .kpi-label{font-size:11px;text-transform:uppercase;letter-spacing:.05em;color:var(--muted)}\n")
          .append("    .kpi-val{font-size:22px;font-weight:800;margin-top:4px;font-variant-numeric:tabular-nums}\n")
          .append("    .kpi-sub{font-size:12px;color:var(--muted);margin-top:2px}\n")
          .append("    table{width:100%;border-collapse:collapse;font-size:13.5px}\n")
          .append("    th,td{padding:10px 10px;border-bottom:1px solid var(--border);text-align:left;vertical-align:top}\n")
          .append("    th{color:var(--muted);font-weight:600;font-size:11.5px;text-transform:uppercase;letter-spacing:.05em}\n")
          .append("    .num{font-variant-numeric:tabular-nums;white-space:nowrap;color:var(--muted)}\n")
          .append("    code{background:var(--surface-2);padding:2px 6px;border-radius:5px;font-size:12px;font-family:ui-monospace,SFMono-Regular,Menlo,monospace}\n")
          .append("    .grid2{display:grid;grid-template-columns:repeat(auto-fit,minmax(210px,1fr));gap:10px}\n")
          .append("    .kv{background:var(--surface-2);border:1px solid var(--border);border-radius:8px;padding:9px 12px;display:flex;justify-content:space-between;align-items:center;gap:8px;font-size:13px}\n")
          .append("    .chips{display:flex;flex-wrap:wrap;gap:8px}\n")
          .append("    .chip{background:var(--surface-2);border:1px solid var(--border);border-radius:999px;padding:4px 10px;font-size:12px;color:var(--text)}\n")
          .append("    .bar-row{display:grid;grid-template-columns:190px 1fr 64px;align-items:center;gap:10px;margin:7px 0;font-size:13px}\n")
          .append("    .bar-track{background:var(--surface-2);border-radius:999px;height:8px;overflow:hidden}\n")
          .append("    .bar-fill{background:var(--brand);height:100%;border-radius:999px}\n")
          .append("    .foot{color:var(--muted);font-size:12px;text-align:center;margin:4px 0 0}\n")
          .append("    @media (max-width:680px){thead{display:none}tr{display:block;border:1px solid var(--border);border-radius:10px;margin-bottom:10px;padding:10px}td{display:block;border:0;padding:3px 0}.bar-row{grid-template-columns:1fr 56px}.bar-track{grid-column:1 / -1}}\n")
          .append("    @media print{body{background:#fff;color:#000;padding:0}.card{border:1px solid #cbd5e1;break-inside:avoid}}\n")
          .append("  </style>\n</head>\n<body>\n<main class=\"wrap\">\n");

        // Header + KPI card
        sb.append("  <section class=\"card\">\n")
          .append("    <div class=\"hdr\">\n")
          .append("      <h1><span class=\"brand\">AntiSeedCracker</span> Diagnostic Report</h1>\n")
          .append("      <span class=\"pill ").append(fails > 0 ? "status-fail" : (warns > 0 ? "status-warning" : "status-pass")).append("\">")
          .append(passed).append("/").append(total).append(" active passed")
          .append(warns > 0 ? " &middot; " + warns + " warn" : "")
          .append(fails > 0 ? " &middot; " + fails + " fail" : "")
          .append(optIns > 0 ? " &middot; " + optIns + " opt-in" : "")
          .append("</span>\n    </div>\n")
          .append("    <div class=\"kpis\">\n")
          .append("      <div class=\"kpi\"><div class=\"kpi-label\">Active Probes</div><div class=\"kpi-val\">")
          .append(passed).append("/").append(total).append("</div><div class=\"kpi-sub\">")
          .append(warns).append(" warn &middot; ").append(fails).append(" fail &middot; ").append(optIns).append(" opt-in</div></div>\n")
          .append("      <div class=\"kpi\"><div class=\"kpi-label\">Config Posture</div><div class=\"kpi-val\"><span class=\"pill ")
          .append(gradeClass).append("\">").append(htmlEscape(grade)).append("</span></div><div class=\"kpi-sub\">Worldgen &amp; Paper Audit</div></div>\n")
          .append("      <div class=\"kpi\"><div class=\"kpi-label\">Probe Latency</div><div class=\"kpi-val\">")
          .append(htmlEscape(totalMsFmt)).append("</div><div class=\"kpi-sub\">PacketEvents ")
          .append(snap.packetEventsInitialized() ? "active" : "inactive").append("</div></div>\n")
          .append("      <div class=\"kpi\"><div class=\"kpi-label\">Runtime</div><div class=\"kpi-val\">")
          .append(htmlEscape(sanitizeText(snap.serverSoftware(), 32))).append("</div><div class=\"kpi-sub\">MC ")
          .append(htmlEscape(sanitizeText(snap.minecraftVersion(), 32))).append(" &middot; Java ").append(snap.javaMajor())
          .append(" &middot; ").append(snap.onlineMode() ? "online-mode" : "offline-mode").append("</div></div>\n")
          .append("    </div>\n")
          .append("    <p class=\"meta\" style=\"margin-top:14px\">")
          .append("<span>Plugin <code>v").append(htmlEscape(sanitizeText(snap.pluginVersion(), 32))).append("</code></span>")
          .append("<span>Players <code>").append(htmlEscape(sanitizeText(snap.playerCountBucket(), 16))).append("</code></span>")
          .append("<span>Report ID <code>").append(htmlEscape(sanitizeHexId(snap.reportId()))).append("</code></span>")
          .append("<span>Generated <code>").append(htmlEscape(sanitizeText(snap.generatedAtUtc(), 32))).append("</code></span>")
          .append("</p>\n  </section>\n");

        // Verification checks table
        sb.append("  <section class=\"card\">\n")
          .append("    <h2>Protection Verification</h2>\n")
          .append("    <table>\n      <thead><tr><th>Status</th><th>Layer</th><th>Latency</th><th>Evidence</th><th>Runtime Details</th></tr></thead>\n      <tbody>\n");

        if (v != null) {
            for (CheckResult c : v.checks()) {
                sb.append("        <tr>\n")
                  .append("          <td><span class=\"pill ").append(statusCssClass(c.status())).append("\">")
                  .append(htmlEscape(statusLabel(c.status()))).append("</span></td>\n")
                  .append("          <td><strong>").append(htmlEscape(sanitizeText(c.label(), 64))).append("</strong></td>\n")
                  .append("          <td class=\"num\">").append(c.durationMicros()).append(" &micro;s</td>\n")
                  .append("          <td><code>").append(htmlEscape(c.evidenceSource().name())).append("</code></td>\n")
                  .append("          <td>").append(htmlEscape(sanitizeText(c.summary(), 180))).append("</td>\n")
                  .append("        </tr>\n");
            }
        }
        sb.append("      </tbody>\n    </table>\n  </section>\n");

        // Config audit grid
        if (audit != null) {
            sb.append("  <section class=\"card\">\n    <h2>Worldgen &amp; Server Config Audit</h2>\n    <div class=\"grid2\">\n");
            appendKv(sb, "Structure Seeds", audit.structuresHardened() ? "Hardened" : "Exposed", audit.structuresHardened());
            appendKv(sb, "Feature Seeds", audit.paperFeatureSeedsRandom() ? "Random (" + audit.featureSeedsInWorldCount() + ")" : "Default", audit.paperFeatureSeedsRandom());
            appendKv(sb, "Paper Anti-Xray", audit.paperAntiXrayEnabled() ? "Mode " + audit.paperAntiXrayEngineMode() : "Disabled", audit.paperAntiXrayEnabled());
            appendKv(sb, "Paper Item Obfuscation", audit.paperItemObfuscationEnabled() ? "Enabled" : "Disabled", audit.paperItemObfuscationEnabled());
            appendKv(sb, "Bedrock Datapack", audit.bedrockDatapackDetected() ? "Detected" : "Vanilla", audit.bedrockDatapackDetected());
            appendKv(sb, "Paper #14587 Risk", audit.paperDualRandomBugRisk() ? "Detected" : "Clear", !audit.paperDualRandomBugRisk());
            appendKv(sb, "Slime Chunk Seed", audit.exposedPaperSlimeSeed() ? "Default" : "Hardened", !audit.exposedPaperSlimeSeed());
            appendKv(sb, "Lodestone Obfuscation", audit.paperLodestoneUnobfuscated() ? "Excluded" : "Protected", !audit.paperLodestoneUnobfuscated());
            sb.append("    </div>\n  </section>\n");
        }

        // Compatibility plugins & event counters
        if (snap.compatPlugins() != null && !snap.compatPlugins().isEmpty()) {
            sb.append("  <section class=\"card\">\n    <h2>Detected Compatibility Plugins</h2>\n    <div class=\"chips\">\n");
            for (String p : snap.compatPlugins()) {
                sb.append("      <span class=\"chip\">").append(htmlEscape(sanitizeText(p, 32))).append("</span>\n");
            }
            sb.append("    </div>\n  </section>\n");
        }

        if (snap.eventCounters() != null && !snap.eventCounters().isEmpty()) {
            long maxCount = 1L;
            for (Long val : snap.eventCounters().values()) {
                if (val != null && val > maxCount) maxCount = val;
            }
            sb.append("  <section class=\"card\">\n    <h2>Audit Event Counters</h2>\n");
            for (Map.Entry<String, Long> e : snap.eventCounters().entrySet()) {
                long count = e.getValue() != null ? Math.max(0L, e.getValue()) : 0L;
                int pct = (int) Math.max(2L, Math.min(100L, Math.round((count * 100.0) / maxCount)));
                sb.append("    <div class=\"bar-row\"><code>").append(htmlEscape(sanitizeText(e.getKey(), 48)))
                  .append("</code><div class=\"bar-track\"><div class=\"bar-fill\" style=\"width:")
                  .append(pct).append("%\"></div></div><span class=\"num\" style=\"text-align:right\">")
                  .append(count).append("</span></div>\n");
            }
            sb.append("  </section>\n");
        }

        sb.append("  <p class=\"foot\">Safe to share publicly. ")
          .append("World seeds, secret.key, server IPs, OS paths, player info, and raw logs are removed.</p>\n")
          .append("</main>\n</body>\n</html>\n");
        return sb.toString();
    }

    private static void appendKv(StringBuilder sb, String key, String value, boolean good) {
        sb.append("      <div class=\"kv\"><span>").append(htmlEscape(key))
          .append("</span><span class=\"pill ").append(good ? "status-pass" : "status-warning").append("\">")
          .append(htmlEscape(value)).append("</span></div>\n");
    }

    static String statusCssClass(Status status) {
        return switch (status) {
            case PASS -> "status-pass";
            case PASS_NATIVE -> "status-native";
            case WARNING -> "status-warning";
            case FAIL -> "status-fail";
            case OPT_IN -> "status-optin";
            case UNVERIFIED -> "status-unverified";
        };
    }

    static String statusLabel(Status status) {
        return switch (status) {
            case PASS -> "PASS";
            case PASS_NATIVE -> "NATIVE";
            case WARNING -> "WARNING";
            case FAIL -> "FAIL";
            case OPT_IN -> "OPT-IN";
            case UNVERIFIED -> "UNVERIFIED";
        };
    }

    public static String bucketPlayerCount(int count) {
        if (count <= 0) return "0";
        if (count <= 10) return "1-10";
        if (count <= 50) return "11-50";
        if (count <= 100) return "51-100";
        return "100+";
    }

    /** Strips C0/C1 control chars, Minecraft legacy formatting, and Unicode BiDi override controls. */
    public static String sanitizeText(String raw, int maxLen) {
        if (raw == null || raw.isEmpty()) return "";
        StringBuilder out = new StringBuilder(Math.min(raw.length(), maxLen));
        boolean skipNext = false;
        for (int i = 0; i < raw.length() && out.length() < maxLen; i++) {
            char c = raw.charAt(i);
            if (skipNext) {
                skipNext = false;
                continue;
            }
            if (c == '\u00A7') { // Minecraft legacy color code
                skipNext = true;
                continue;
            }
            if (c <= 0x1F || (c >= 0x7F && c <= 0x9F)) continue;
            if ((c >= 0x202A && c <= 0x202E) || (c >= 0x2066 && c <= 0x2069)
                    || c == 0x200E || c == 0x200F || c == 0x061C) continue;
            out.append(c);
        }
        return out.toString().trim();
    }

    public static String htmlEscape(String text) {
        if (text == null || text.isEmpty()) return "";
        StringBuilder out = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&#x27;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }

    private static String sanitizeHexId(String id) {
        if (id == null) return "00000000";
        StringBuilder sb = new StringBuilder(8);
        for (int i = 0; i < id.length() && sb.length() < 8; i++) {
            char c = Character.toLowerCase(id.charAt(i));
            if ((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f')) sb.append(c);
        }
        return sb.isEmpty() ? "00000000" : sb.toString();
    }

    private static String randomHex8() {
        return String.format(Locale.ROOT, "%08x", RANDOM.nextInt());
    }

    private static Path safeResolve(Path realDir, String filename) throws IOException {
        Path target = realDir.resolve(filename).normalize();
        if (!target.startsWith(realDir)) {
            throw new IOException("Path traversal rejected.");
        }
        if (Files.exists(target) && Files.isSymbolicLink(target)) {
            throw new IOException("Refusing to overwrite symbolic link.");
        }
        return target;
    }

    private static void atomicWrite(Path realDir, Path target, byte[] bytes) throws IOException {
        Path tmp = safeResolve(realDir, target.getFileName().toString() + ".tmp");
        Files.write(tmp, bytes);
        try {
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException atomicUnsupported) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static void rotateOldBundles(Path realDir, int maxKeepBundles) {
        int maxFiles = Math.max(0, maxKeepBundles * 2);
        try (Stream<Path> stream = Files.list(realDir)) {
            List<Path> files = stream
                    .filter(p -> Files.isRegularFile(p, java.nio.file.LinkOption.NOFOLLOW_LINKS))
                    .filter(p -> {
                        String n = p.getFileName().toString();
                        return n.startsWith("report-") && (n.endsWith(".json") || n.endsWith(".html"));
                    })
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .toList();
            int excess = files.size() - maxFiles;
            for (int i = 0; i < excess; i++) {
                try {
                    Files.deleteIfExists(files.get(i));
                } catch (IOException ignored) { }
            }
        } catch (IOException ignored) { }
    }
}
