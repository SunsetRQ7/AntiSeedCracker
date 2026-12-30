package me.sunsetrqsv.antiseedcracker.util;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;
import me.sunsetrqsv.antiseedcracker.scheduler.FoliaSchedulerUtil;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.logging.Logger;

/**
 * Modrinth v2 update checker targeting {@code https://modrinth.com/project/gQUW81Bf}.
 * Uses {@code ?include_changelog=false} to reduce payload size, filters client-side for
 * {@code status == "listed"} and {@code version_type == "release"}, and auto-closes the
 * Java 25 {@link HttpClient} after the one-shot request.
 */
public final class UpdateChecker {

    private static final String API_URL           = "https://api.modrinth.com/v2/project/%s/version?include_changelog=false";
    private static final String PROJECT_URL       = "https://modrinth.com/project/%s";
    private static final String USER_AGENT        = "SunsetRQ7/AntiSeedCracker/%s (https://github.com/SunsetRQ7/AntiSeedCracker/issues)";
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
        this.currentVersion = PlatformUtil.getPluginVersion(plugin);
        this.projectId      = projectId;
    }

    public void checkAsync() {
        if (projectId == null || projectId.isBlank()
                || projectId.equalsIgnoreCase(UNSET_PLACEHOLDER)) {
            log.info("Update checker skipped - set "
                    + "'update_checker.modrinth_id' in config.yml.");
            return;
        }
        FoliaSchedulerUtil.runAsync(plugin, this::perform);
    }

    public String  getLatestVersion()  { return latestVersion; }
    public boolean isUpToDate()        { return upToDate; }
    public String  getCurrentVersion() { return currentVersion; }
    public String  getProjectId()      { return projectId; }
    public String  getProjectUrl()     { return String.format(PROJECT_URL, encodePathSegment(projectId)); }

    /**
     * Numeric multi-segment SemVer comparison (handles 3- or 4-part versions like 3.5.0.3 vs 5.3.0,
     * strips leading 'v' and build metadata, and honors SemVer pre-release precedence so
     * {@code 5.3.0} is newer than {@code 5.3.0-beta.1} while {@code 5.3.0-beta.1} is not newer
     * than {@code 5.3.0}).
     */
    public static boolean isNewerVersion(String candidate, String current) {
        if (candidate == null || current == null || candidate.isBlank() || current.isBlank()) return false;
        int[] a = parseVersionParts(candidate);
        int[] b = parseVersionParts(current);
        int max = Math.max(a.length, b.length);
        for (int i = 0; i < max; i++) {
            int va = i < a.length ? a[i] : 0;
            int vb = i < b.length ? b[i] : 0;
            if (va != vb) return va > vb;
        }
        String candPre = extractPreRelease(candidate);
        String currPre = extractPreRelease(current);
        if (candPre == null && currPre == null) return false;
        if (candPre == null) return true;
        if (currPre == null) return false;
        return comparePreRelease(candPre, currPre) > 0;
    }

    /**
     * Selects the newest {@code status == "listed"} and {@code version_type == "release"} entry
     * from a Modrinth {@code /v2/project/{id}/version} JSON array (falling back to the first
     * listed entry if no release exists).
     */
    static String selectLatestReleaseVersion(JsonArray versions) {
        if (versions == null || versions.isEmpty()) return null;
        String fallbackListed = null;
        for (JsonElement el : versions) {
            if (!el.isJsonObject()) continue;
            JsonObject obj = el.getAsJsonObject();
            String status = readString(obj, "status");
            if (status != null && !status.equalsIgnoreCase("listed")) {
                continue;
            }
            String number = readString(obj, "version_number");
            if (number == null || number.isBlank()) continue;
            if (fallbackListed == null) {
                fallbackListed = number;
            }
            String versionType = readString(obj, "version_type");
            if (versionType == null || versionType.equalsIgnoreCase("release")) {
                return number;
            }
        }
        return fallbackListed;
    }

    private static String readString(JsonObject obj, String key) {
        JsonElement el = obj.get(key);
        if (el == null || el.isJsonNull() || !el.isJsonPrimitive()) return null;
        return el.getAsString();
    }

    private static String extractPreRelease(String version) {
        String clean = version.trim();
        int plus = clean.indexOf('+');
        if (plus >= 0) clean = clean.substring(0, plus);
        int dash = clean.indexOf('-');
        return dash >= 0 && dash + 1 < clean.length() ? clean.substring(dash + 1) : null;
    }

    private static int comparePreRelease(String a, String b) {
        String[] pa = a.split("\\.");
        String[] pb = b.split("\\.");
        int min = Math.min(pa.length, pb.length);
        for (int i = 0; i < min; i++) {
            if (pa[i].equals(pb[i])) continue;
            boolean na = pa[i].chars().allMatch(Character::isDigit) && !pa[i].isEmpty();
            boolean nb = pb[i].chars().allMatch(Character::isDigit) && !pb[i].isEmpty();
            if (na && nb) {
                try {
                    return Integer.compare(Integer.parseInt(pa[i]), Integer.parseInt(pb[i]));
                } catch (NumberFormatException ignored) { }
            }
            if (na) return -1;
            if (nb) return 1;
            return pa[i].compareTo(pb[i]);
        }
        return Integer.compare(pa.length, pb.length);
    }

    private static String encodePathSegment(String value) {
        if (value == null) return "";
        return URLEncoder.encode(value.trim(), StandardCharsets.UTF_8).replace("+", "%20");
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
        if (!plugin.isEnabled()) return;
        try (HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build()) {

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(String.format(API_URL, encodePathSegment(projectId))))
                    .header("User-Agent", String.format(USER_AGENT, currentVersion))
                    .header("Accept", "application/json")
                    .timeout(Duration.ofSeconds(10))
                    .GET()
                    .build();

            HttpResponse<String> response =
                    client.send(request, HttpResponse.BodyHandlers.ofString());
            if (!plugin.isEnabled()) return;

            int status = response.statusCode();
            if (status == 404) {
                log.warning("Update checker: project '"
                        + projectId + "' not found on Modrinth.");
                return;
            }
            if (status == 429) {
                String reset = response.headers().firstValue("X-Ratelimit-Reset").orElse("?");
                log.fine("Update checker rate-limited by Modrinth (reset in " + reset + "s).");
                return;
            }
            if (status != 200) {
                log.fine("Update checker: HTTP " + status);
                return;
            }

            JsonElement parsed = JsonParser.parseString(response.body());
            if (!parsed.isJsonArray()) {
                log.fine("Update checker: unexpected non-array JSON response.");
                return;
            }
            JsonArray versions = parsed.getAsJsonArray();
            String selected = selectLatestReleaseVersion(versions);
            if (selected == null) return;

            latestVersion = selected;

            if (!isNewerVersion(latestVersion, currentVersion)) {
                upToDate = true;
                log.info("Running latest version (v" + currentVersion + ").");
            } else {
                upToDate = false;
                log.warning("================================================");
                log.warning("   AntiSeedCracker - Update Available!");
                log.warning("   Current : v" + currentVersion);
                log.warning("   Latest  : v" + latestVersion);
                log.warning("   " + getProjectUrl());
                log.warning("================================================");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.fine("Update check failed: " + e.getMessage());
        }
    }
}
