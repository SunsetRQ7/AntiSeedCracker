package me.sunsetrqsv.antiseedcracker;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import me.sunsetrqsv.antiseedcracker.audit.WorldConfigAuditor;
import me.sunsetrqsv.antiseedcracker.seed.SeedManager;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Release-readiness regression guards:
 * 1. Verifies zero hype / version-fluff / AI-sounding buzzwords in user-facing config, plugin.yml,
 *    and ProtectionVerifier outputs.
 * 2. Verifies pure Spigot/CraftBukkit servers do not receive false Paper-only feature-seeds warnings.
 */
final class ReleaseQualityAndParityTest {

    private static final Pattern BANNED_USER_FACING_JARGON = Pattern.compile(
            "(?i)(v2\\.0|v4\\.0|Recon\\s+4\\.0|Quantum-Physics|Rényi|Renyi|QJSD|Schnakenberg|"
                    + "8-Channel|Zero-oracle|Discrete\\s+Laplace|zero\\s+vanilla\\s+gameplay\\s+breakage|"
                    + "Dedicated\\s+Anti-ESP)"
    );

    @Test
    void configAndPluginYmlContainNoHypeOrVersionFluff() throws IOException {
        String configYml = readResource("/config.yml");
        String pluginYml = readResource("/plugin.yml");

        assertFalse(BANNED_USER_FACING_JARGON.matcher(configYml).find(),
                "config.yml must not contain hype or raw math jargon: " + firstMatch(configYml));
        assertFalse(BANNED_USER_FACING_JARGON.matcher(pluginYml).find(),
                "plugin.yml must not contain hype or version fluff: " + firstMatch(pluginYml));
        assertTrue(pluginYml.contains("generate-bedrock-datapack"),
                "plugin.yml manage permission should document generate-bedrock-datapack");
    }

    @Test
    void protectionVerifierSummariesUsePlainHonestLanguage() {
        SeedManager sm = new SeedManager();
        List<ProtectionVerifier.CheckResult> results = List.of(
                ProtectionVerifier.probeHashedSeed(true, true, ServerVersion.V_26_3, sm),
                ProtectionVerifier.probeHashedSeed(true, true, ServerVersion.V_26_4, sm),
                ProtectionVerifier.probeBrigadierCommandShield(true),
                ProtectionVerifier.probeEnchantmentRng(true, true, true, true, sm),
                ProtectionVerifier.probeGlobalSoundShield(true, true, 128, true),
                ProtectionVerifier.probeExplorerMapScrubber(true, true, sm),
                ProtectionVerifier.probeAntiEspShield(true, true),
                ProtectionVerifier.probeAntiEspShield(false, true),
                ProtectionVerifier.probeStructureReconMonitor(true, true)
        );

        for (ProtectionVerifier.CheckResult r : results) {
            assertFalse(BANNED_USER_FACING_JARGON.matcher(r.summary()).find(),
                    "Probe '" + r.id() + "' summary must not contain hype/jargon: " + r.summary());
            assertFalse(BANNED_USER_FACING_JARGON.matcher(r.label()).find(),
                    "Probe '" + r.id() + "' label must not contain hype/jargon: " + r.label());
        }
    }

    @Test
    void pureSpigotServerDoesNotReceiveFalsePaperFeatureSeedWarning() {
        // Pure Spigot server with all 22 spigot.yml salts randomized and no paper-world-defaults.yml.
        WorldConfigAuditor.AuditReport spigotHardened = new WorldConfigAuditor.AuditReport(
                true, 22, 22, List.of(),
                false, false, false, false, 1,
                false, false, false, 0,
                false, false, false, false
        );
        ProtectionVerifier.CheckResult check = ProtectionVerifier.probePaperWorldgenConfig(spigotHardened);
        assertFalse(check.summary().contains("feature-seeds"),
                "Pure Spigot servers should not be told to harden Paper-only feature-seeds: " + check.summary());
        assertEquals(ProtectionVerifier.Status.PASS, check.status(),
                "Hardened pure Spigot server with no exposed salts or weak seed should pass worldgen check");
    }

    private static String readResource(String path) throws IOException {
        try (InputStream in = ReleaseQualityAndParityTest.class.getResourceAsStream(path)) {
            assertNotNull(in, "Missing classpath resource: " + path);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String firstMatch(String text) {
        var m = BANNED_USER_FACING_JARGON.matcher(text);
        return m.find() ? m.group() : "";
    }
}
