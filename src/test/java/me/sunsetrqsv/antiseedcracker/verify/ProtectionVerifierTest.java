package me.sunsetrqsv.antiseedcracker.verify;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import me.sunsetrqsv.antiseedcracker.audit.WorldConfigAuditor;
import me.sunsetrqsv.antiseedcracker.seed.SeedManager;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier.CheckResult;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier.Status;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class ProtectionVerifierTest {

    @Test
    void hashedSeedProbeDistinguishesNative264AndLiveHmac() {
        SeedManager sm = new SeedManager();

        CheckResult native264 = ProtectionVerifier.probeHashedSeed(true, true, ServerVersion.V_26_4, sm);
        assertEquals(Status.PASS_NATIVE, native264.status());

        CheckResult active263 = ProtectionVerifier.probeHashedSeed(true, true, ServerVersion.V_26_3, sm);
        assertEquals(Status.PASS, active263.status());

        CheckResult missingPe = ProtectionVerifier.probeHashedSeed(true, false, ServerVersion.V_26_3, sm);
        assertEquals(Status.FAIL, missingPe.status());
    }

    @Test
    void brigadierProbeBlocksAllBypassPayloadsAndAllowsBenignCommands() {
        CheckResult active = ProtectionVerifier.probeBrigadierCommandShield(true);
        assertEquals(Status.PASS, active.status());

        CheckResult missing = ProtectionVerifier.probeBrigadierCommandShield(false);
        assertEquals(Status.FAIL, missing.status());
    }

    @Test
    void enchantSoundMapAndReconProbesReturnHonestStatuses() {
        SeedManager sm = new SeedManager();

        assertEquals(Status.PASS, ProtectionVerifier.probeEnchantmentRng(true, true, true, true, sm).status());
        assertEquals(Status.WARNING, ProtectionVerifier.probeEnchantmentRng(true, false, true, false, sm).status());

        assertEquals(Status.PASS, ProtectionVerifier.probeGlobalSoundShield(true, true, 128, true).status());
        assertEquals(Status.WARNING, ProtectionVerifier.probeGlobalSoundShield(true, false, 128, true).status());
        assertEquals(Status.FAIL, ProtectionVerifier.probeGlobalSoundShield(true, true, 128, false).status());

        // Explorer Map Scrubber is opt-in by default -> must report OPT_IN, never FAIL or fake PASS.
        assertEquals(Status.OPT_IN, ProtectionVerifier.probeExplorerMapScrubber(false, true, sm).status());
        assertEquals(Status.PASS, ProtectionVerifier.probeExplorerMapScrubber(true, true, sm).status());

        assertEquals(Status.PASS, ProtectionVerifier.probeStructureReconMonitor(true, true).status());
        assertEquals(Status.FAIL, ProtectionVerifier.probeStructureReconMonitor(true, false).status());
    }

    @Test
    void paperWorldgenProbeFlagsPaper14587AsFailAndHardenedAsPass() {
        var paper14587 = new WorldConfigAuditor.AuditReport(
                false, 22, 0, List.of(), true, true, true, true, 2, true, false, false, 0, true, false, false, false);
        assertEquals(Status.FAIL, ProtectionVerifier.probePaperWorldgenConfig(paper14587).status());

        var hardened = new WorldConfigAuditor.AuditReport(
                false, 22, 0, List.of(), true, true, true, true, 2, false, false, false, 261, true, false, false, true);
        assertEquals(Status.PASS, ProtectionVerifier.probePaperWorldgenConfig(hardened).status());

        assertEquals(Status.UNVERIFIED, ProtectionVerifier.probePaperWorldgenConfig(null).status());
    }
}
