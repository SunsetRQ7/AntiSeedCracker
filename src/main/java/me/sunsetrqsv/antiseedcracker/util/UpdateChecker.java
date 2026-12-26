package me.sunsetrqsv.antiseedcracker.util;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;
import me.sunsetrqsv.antiseedcracker.scheduler.FoliaSchedulerUtil;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.logging.Logger;

public final class UpdateChecker {

    private static final String API_URL           = "https://api.modrinth.com/v2/project/%s/version";
    private static final String USER_AGENT        = "AntiSeedCracker/%s (Modrinth; contact SunsetRQ7_)";
    private static final String UNSET_PLACEHOLDER = "YOUR_MODRINTH_PROJECT_ID";

    private final AntiSeedCrackerPlugin plugin;
    private final Logger                log;
    private final String                currentVersion;
    private final String                projectId;

    private volatile String  latestVersion = null;
    private volatile boolean upToDate      = true;

    public UpdateChecker(AntiSeedCrackerPlugin plugin, String projectId) {
        this.plugin         = plugin;
        this.log            = plugin.getLogger();
        this.currentVersion = plugin.getPluginMeta().getVersion();
        this.projectId      = projectId;
    }

    public void checkAsync() {
        if (projectId == null || projectId.isBlank()
                || projectId.equalsIgnoreCase(UNSET_PLACEHOLDER)) {
            log.info("[AntiSeedCracker] Update checker skipped - set "
                    + "'update_checker.modrinth_id' in config.yml.");
            return;
        }
        FoliaSchedulerUtil.runAsync(plugin, this::perform);
    }

    public String  getLatestVersion()  { return latestVersion; }
    public boolean isUpToDate()        { return upToDate; }
    public String  getCurrentVersion() { return currentVersion; }

    /**
     * Numeric multi-segment SemVer comparison (handles 3- or 4-part versions like 3.5.0.3 vs 4.0.0
     * and strips leading 'v' or pre-release suffixes) so newer dev/release builds never trigger
     * false update alerts against an older published version.
     */
    public static boolean isNewerVersion(String candidate, String current) {
        if (candidate == null || current == null) return false;
        int[] a = parseVersionParts(candidate);
        int[] b = parseVersionParts(current);
        int max = Math.max(a.length, b.length);
        for (int i = 0; i < max; i++) {
            int va = i < a.length ? a[i] : 0;
            int vb = i < b.length ? b[i] : 0;
            if (va != vb) return va > vb;
        }
        return false;
    }

    private static int[] parseVersionParts(String version) {
        String clean = version.trim();
        if (clean.startsWith("v") || clean.startsWith("V")) {
            clean = clean.substring(1);
        }
        int dash = clean.indexOf('-');
        if (dash >= 0) clean = clean.substring(0, dash);
        int plus = clean.indexOf('+');
        if (plus >= 0) clean = clean.substring(0, plus);

        String[] tokens = clean.split("\\.");
        int[] parts = new int[tokens.length];
        for (int i = 0; i < tokens.length; i++) {
            try {
                parts[i] = Integer.parseInt(tokens[i].replaceAll("[^0-9]", ""));
            } catch (NumberFormatException ignored) {
                parts[i] = 0;
            }
        }
        return parts;
    }

    private void perform() {
        try {
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .build();

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(String.format(API_URL, projectId)))
                    .header("User-Agent", String.format(USER_AGENT, currentVersion))
                    .timeout(Duration.ofSeconds(10))
                    .GET()
                    .build();

            HttpResponse<String> response =
                    client.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() == 404) {
                log.warning("[AntiSeedCracker] Update checker: project '"
                        + projectId + "' not found on Modrinth.");
                return;
            }
            if (response.statusCode() != 200) {
                log.fine("[AntiSeedCracker] Update checker: HTTP " + response.statusCode());
                return;
            }

            JsonArray versions = JsonParser.parseString(response.body()).getAsJsonArray();
            if (versions.isEmpty()) return;

            latestVersion = versions.get(0).getAsJsonObject()
                    .get("version_number").getAsString();

            if (!isNewerVersion(latestVersion, currentVersion)) {
                upToDate = true;
                log.info("[AntiSeedCracker] Running latest version (v" + currentVersion + ").");
            } else {
                upToDate = false;
                log.warning("================================================");
                log.warning("   AntiSeedCracker - Update Available!");
                log.warning("   Current : v" + currentVersion);
                log.warning("   Latest  : v" + latestVersion);
                log.warning("   https://modrinth.com/plugin/" + projectId);
                log.warning("================================================");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.fine("[AntiSeedCracker] Update check failed: " + e.getMessage());
        }
    }
}
