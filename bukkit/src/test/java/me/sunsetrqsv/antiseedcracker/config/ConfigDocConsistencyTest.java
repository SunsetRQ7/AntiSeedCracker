package me.sunsetrqsv.antiseedcracker.config;

import me.sunsetrqsv.antiseedcracker.commands.AdminCommand;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

final class ConfigDocConsistencyTest {

    private static final Path REPO_ROOT = resolveRepoRoot();

    private static Path resolveRepoRoot() {
        Path cwd = Path.of("").toAbsolutePath();
        if (Files.isRegularFile(cwd.resolve("settings.gradle.kts"))) {
            return cwd;
        }
        if (cwd.getParent() != null && Files.isRegularFile(cwd.getParent().resolve("settings.gradle.kts"))) {
            return cwd.getParent();
        }
        return cwd;
    }

    @Test
    void toggleSpecsMatchConfigYmlDefaults() {
        Path configPath = REPO_ROOT.resolve("bukkit/src/main/resources/config.yml");
        assertTrue(Files.isRegularFile(configPath), "config.yml missing at " + configPath);
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(configPath.toFile());

        Map<String, AdminCommand.ToggleSpec> specs = AdminCommand.getToggleSpecs();
        assertFalse(specs.isEmpty());

        for (Map.Entry<String, AdminCommand.ToggleSpec> entry : specs.entrySet()) {
            String key = entry.getKey();
            AdminCommand.ToggleSpec spec = entry.getValue();
            assertTrue(cfg.contains(spec.configPath()),
                    "Toggle '" + key + "' references missing config.yml path: " + spec.configPath());
            assertEquals(cfg.getBoolean(spec.configPath()), spec.defaultValue(),
                    "Toggle '" + key + "' defaultValue drifts from config.yml for " + spec.configPath());
        }
    }

    @Test
    void pluginConfigMatchesConfigYmlDefaults() {
        Path configPath = REPO_ROOT.resolve("bukkit/src/main/resources/config.yml");
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(configPath.toFile());
        PluginConfig pc = new PluginConfig(cfg);

        assertEquals(cfg.getBoolean("structure_protection.end_spikes.enabled"), pc.isEndSpikesEnabled());
        assertEquals(cfg.getBoolean("structure_protection.end_cities.enabled"), pc.isEndCitiesEnabled());
        assertEquals(cfg.getBoolean("eye_of_ender_protection.enabled"), pc.isEyeOfEnderEnabled());
        assertEquals(cfg.getBoolean("treasure_map_protection.enabled"), pc.isTreasureMapProtectionEnabled());
        assertEquals(cfg.getBoolean("slime_chunk_obfuscation.enabled"), pc.isSlimeChunkObfuscationEnabled());
        assertEquals(cfg.getBoolean("structure_recon_monitor.enabled"), pc.isStructureReconMonitorEnabled());
        assertEquals(cfg.getBoolean("coordinate_protection.spoof_global_sounds"), pc.isSpoofGlobalSounds());
        assertEquals(cfg.getBoolean("coordinate_protection.spoof_distant_thunder"), pc.isSpoofDistantThunder());
    }

    @Test
    void buildVersionMatchesPluginYmlAndReadme() throws IOException {
        String gradleBuild = Files.readString(REPO_ROOT.resolve("build.gradle.kts"), StandardCharsets.UTF_8);
        Matcher verM = Pattern.compile("version\\s*=\\s*\"([^\"]+)\"").matcher(gradleBuild);
        assertTrue(verM.find(), "Could not locate AntiSeedCracker version in build.gradle.kts");
        String version = verM.group(1).trim();

        String pluginYml = Files.readString(REPO_ROOT.resolve("bukkit/src/main/resources/plugin.yml"), StandardCharsets.UTF_8);
        assertTrue(pluginYml.contains("version: '" + version + "'") || pluginYml.contains("version: " + version),
                "plugin.yml version does not match build.gradle.kts (" + version + ")");

        String readme = Files.readString(REPO_ROOT.resolve("README.md"), StandardCharsets.UTF_8);
        assertTrue(readme.contains(version),
                "README.md does not reference version (" + version + ")");
    }

    @Test
    void docsReferenceExistingGithubWorkflows() throws IOException {
        Pattern wfRef = Pattern.compile("\\.github/workflows/([a-zA-Z0-9_.-]+\\.yml)|actions/workflows/([a-zA-Z0-9_.-]+\\.yml)");
        for (String rel : new String[]{"README.md", "docs/THREAT_MODEL.md"}) {
            String content = Files.readString(REPO_ROOT.resolve(rel), StandardCharsets.UTF_8);
            Matcher m = wfRef.matcher(content);
            while (m.find()) {
                String wfName = m.group(1) != null ? m.group(1) : m.group(2);
                Path wfPath = REPO_ROOT.resolve(".github/workflows").resolve(wfName);
                assertTrue(Files.isRegularFile(wfPath),
                        rel + " references non-existent workflow file: .github/workflows/" + wfName);
            }
        }
    }

    @Test
    void licenseMatchesGpl3OnlyAcrossRepo() throws IOException {
        String license = Files.readString(REPO_ROOT.resolve("LICENSE"), StandardCharsets.UTF_8);
        assertTrue(license.contains("GNU GENERAL PUBLIC LICENSE") && license.contains("Version 3, 29 June 2007"),
                "LICENSE must contain official GNU General Public License Version 3 text");

        String readme = Files.readString(REPO_ROOT.resolve("README.md"), StandardCharsets.UTF_8);

        assertTrue(readme.contains("GPL-3.0-only"),
                "README.md must reference GPL-3.0-only");
        assertTrue(!readme.contains("License: MIT"),
                "README.md must not retain stale MIT license badge");
    }
}
