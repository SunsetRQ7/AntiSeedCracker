package me.sunsetrqsv.antiseedcracker.report;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;
import me.sunsetrqsv.antiseedcracker.audit.WorldConfigAuditor;
import me.sunsetrqsv.antiseedcracker.database.DatabaseManager;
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
                sanitizeText(Bukkit.getMinecraftVersion(), 32),
                Runtime.version().feature(),
                Bukkit.getOnlineMode(),
                bucketPlayerCount(Bukkit.getOnlinePlayers().size()),
                sanitizeText(plugin.getPluginMeta().getVersion(), 32),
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

        StringBuilder sb = new StringBuilder(4096);
        sb.append("<!doctype html>\n<html lang=\"en\">\n<head>\n")
          .append("  <meta charset=\"utf-8\">\n")
          .append("  <meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; style-src 'unsafe-inline'; img-src data:; form-action 'none'; base-uri 'none';\">\n")
          .append("  <meta name=\"referrer\" content=\"no-referrer\">\n")
          .append("  <title>AntiSeedCracker Diagnostic Report</title>\n")
          .append("  <style>\n")
          .append("    body{background:#0b0e11;color:#e6edf3;font-family:system-ui,-apple-system,sans-serif;margin:24px;line-height:1.5}\n")
          .append("    .card{max-width:920px;margin:0 auto;background:#11161d;border:1px solid #222933;border-radius:12px;padding:20px 24px}\n")
          .append("    .hdr{display:flex;justify-content:space-between;align-items:center;border-bottom:1px solid #222933;padding-bottom:12px;margin-bottom:16px}\n")
          .append("    h1{font-size:20px;margin:0}\n")
          .append("    .pill{padding:4px 12px;border-radius:999px;font-weight:700;font-size:12px;display:inline-block}\n")
          .append("    .status-pass{background:#103824;color:#34d399}\n")
          .append("    .status-native{background:#0f2e3a;color:#38bdf8}\n")
          .append("    .status-warning{background:#3f260c;color:#fb923c}\n")
          .append("    .status-fail{background:#451217;color:#f87171}\n")
          .append("    .status-optin{background:#232a35;color:#9ca3af}\n")
          .append("    .meta{color:#9ca3af;font-size:13px;margin:0 0 16px}\n")
          .append("    table{width:100%;border-collapse:collapse;font-size:14px}\n")
          .append("    th,td{padding:10px 12px;border-bottom:1px solid #222933;text-align:left;vertical-align:top}\n")
          .append("    th{color:#9ca3af;font-weight:600;font-size:12px;text-transform:uppercase;letter-spacing:.04em}\n")
          .append("    code{background:#1a212b;padding:2px 6px;border-radius:4px;font-size:12px}\n")
          .append("    .foot{color:#8b949e;font-size:12px;margin-top:16px}\n")
          .append("  </style>\n</head>\n<body>\n<div class=\"card\">\n")
          .append("  <div class=\"hdr\">\n")
          .append("    <h1>Protection Verification</h1>\n")
          .append("    <span class=\"pill ").append(fails > 0 ? "status-fail" : (warns > 0 ? "status-warning" : "status-pass")).append("\">")
          .append(passed).append("/").append(total).append(" active passed")
          .append(warns > 0 ? " &middot; " + warns + " warn" : "")
          .append(fails > 0 ? " &middot; " + fails + " fail" : "")
          .append(optIns > 0 ? " &middot; " + optIns + " opt-in" : "")
          .append("</span>\n  </div>\n")
          .append("  <p class=\"meta\">AntiSeedCracker <code>v").append(htmlEscape(sanitizeText(snap.pluginVersion(), 32)))
          .append("</code> &middot; ").append(htmlEscape(sanitizeText(snap.serverSoftware(), 32)))
          .append(" <code>").append(htmlEscape(sanitizeText(snap.minecraftVersion(), 32)))
          .append("</code> &middot; Java ").append(snap.javaMajor())
          .append(" &middot; Players: <code>").append(htmlEscape(sanitizeText(snap.playerCountBucket(), 16)))
          .append("</code> &middot; Report ID: <code>").append(htmlEscape(sanitizeHexId(snap.reportId())))
          .append("</code> &middot; Generated: <code>").append(htmlEscape(sanitizeText(snap.generatedAtUtc(), 32)))
          .append("</code></p>\n")
          .append("  <table>\n    <thead><tr><th>Status</th><th>Layer</th><th>Evidence</th><th>Runtime Details</th></tr></thead>\n    <tbody>\n");

        if (v != null) {
            for (CheckResult c : v.checks()) {
                sb.append("      <tr>\n")
                  .append("        <td><span class=\"pill ").append(statusCssClass(c.status())).append("\">")
                  .append(htmlEscape(statusLabel(c.status()))).append("</span></td>\n")
                  .append("        <td>").append(htmlEscape(sanitizeText(c.label(), 64))).append("</td>\n")
                  .append("        <td><code>").append(htmlEscape(c.evidenceSource().name())).append("</code></td>\n")
                  .append("        <td>").append(htmlEscape(sanitizeText(c.summary(), 180))).append("</td>\n")
                  .append("      </tr>\n");
            }
        }

        sb.append("    </tbody>\n  </table>\n")
          .append("  <p class=\"foot\">Sanitized for public GitHub issues (profile: <code>strict_public_github</code>). ")
          .append("World seeds, secret.key, server IPs, OS paths, player PII, and raw logs are strictly excluded.</p>\n")
          .append("</div>\n</body>\n</html>\n");
        return sb.toString();
    }

    static String statusCssClass(Status status) {
        return switch (status) {
            case PASS -> "status-pass";
            case PASS_NATIVE -> "status-native";
            case WARNING -> "status-warning";
            case FAIL -> "status-fail";
            case OPT_IN, UNVERIFIED -> "status-optin";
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
