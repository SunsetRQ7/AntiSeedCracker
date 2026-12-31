package me.sunsetrqsv.antiseedcracker;

import me.sunsetrqsv.antiseedcracker.listeners.CommandProtectionListener;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor.ConfidenceBand;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor.PlayerInspectSnapshot;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor.ReconEvaluation;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor.ReconTier;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor.VisitSample;
import me.sunsetrqsv.antiseedcracker.util.CommandUtil;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

final class PsychAndBugfixRegressionTest {

    private static List<VisitSample> zigzagFiveStructures() {
        long t0 = 1_000_000L;
        return List.of(
                new VisitSample(t0, "desert_pyramid", 0, 0, 9.0, 9.0, 9.17),
                new VisitSample(t0 + 90_000L, "jungle_pyramid", 600, 100, 9.0, 9.0, 9.17),
                new VisitSample(t0 + 180_000L, "igloo", 200, 700, 9.0, 9.0, 9.17),
                new VisitSample(t0 + 270_000L, "swamp_hut", 800, 900, 9.0, 9.0, 9.17),
                new VisitSample(t0 + 360_000L, "pillager_outpost", 300, 1400, 9.0, 0.0, 9.17)
        );
    }

    @Test
    void offlineSnapshotPreservesBehavioralProfileAfterDisconnect() {
        List<VisitSample> visits = zigzagFiveStructures();
        ReconEvaluation eval = StructureReconMonitor.evaluateVisits(visits, 0, 0, 0);
        var profile = StructureReconMonitor.evaluateQuantumPhysics(visits, eval, 0);
        assertEquals(ConfidenceBand.CRITICAL, profile.confidenceBand());

        PlayerInspectSnapshot online = new PlayerInspectSnapshot(
                UUID.randomUUID(), "SuspectAlt", 2_000_000L, 1, true, eval, profile);
        PlayerInspectSnapshot offline = StructureReconMonitor.markSnapshotOffline(online, 2_010_000L);

        assertFalse(offline.online());
        assertEquals(2_010_000L, offline.capturedAtMs());
        assertEquals(ConfidenceBand.CRITICAL, offline.quantumProfile().confidenceBand(),
                "Disconnecting must never wipe a suspect's behavioral profile");
        assertTrue(offline.quantumProfile().touchAndGoSignature());
        assertEquals(profile.narrative(), offline.quantumProfile().narrative());
    }

    @Test
    void activeSurvivalLooterWithMultipleInteractionsNotFlaggedSuspicious() {
        List<VisitSample> visits = zigzagFiveStructures();

        ReconEvaluation touchAndGo = StructureReconMonitor.evaluateVisits(visits, 0, 0, 0);
        assertEquals(ReconTier.SUSPICIOUS, touchAndGo.tier(),
                "Touch-and-go (0 interactions) across 5 structures must still be flagged SUSPICIOUS");

        ReconEvaluation activeLooter = StructureReconMonitor.evaluateVisits(visits, 0, 0, 6);
        assertEquals(ReconTier.ELEVATED, activeLooter.tier(),
                "Active survival player interacting with chests/blocks at every structure must be downgraded to ELEVATED to prevent false-positive staff alerts");
    }

    @Test
    void humanReadableNarrativeAvoidsOpaquePhysicsJargon() {
        List<VisitSample> visits = zigzagFiveStructures();
        ReconEvaluation eval = StructureReconMonitor.evaluateVisits(visits, 0, 0, 0);
        var qp = StructureReconMonitor.evaluateQuantumPhysics(visits, eval, 0);

        assertTrue(qp.narrative().contains("High-likelihood seed recon"),
                "Narrative must clearly state the verdict: " + qp.narrative());
        assertTrue(qp.narrative().contains("0 chest/block interactions"),
                "Narrative must explain concrete player behavior: " + qp.narrative());
        assertFalse(qp.narrative().contains("non-equilibrium"),
                "Narrative should not use opaque physics jargon: " + qp.narrative());
        assertFalse(qp.narrative().contains("QJSD="),
                "Narrative should not dump raw QJSD acronym into plain summary: " + qp.narrative());
    }

    @Test
    void probingAlertCooldownPreventsStaffAlarmFatigue() {
        long t0 = 10_000_000L;
        assertTrue(CommandProtectionListener.shouldBroadcastProbingAlert(null, t0, 60_000L));
        assertFalse(CommandProtectionListener.shouldBroadcastProbingAlert(t0, t0 + 15_000L, 60_000L),
                "Repeated /seed spam within cooldown must not flood staff chat");
        assertTrue(CommandProtectionListener.shouldBroadcastProbingAlert(t0, t0 + 60_000L, 60_000L));
    }

    @Test
    void adminCommandRootDetectionSharedAcrossBukkitAndSponge() {
        assertTrue(CommandUtil.isAdminCommandRoot("asc"));
        assertTrue(CommandUtil.isAdminCommandRoot("antiseedcracker"));
        assertTrue(CommandUtil.isAdminCommandRoot("antiseedcracker:asc status"));
        assertFalse(CommandUtil.isAdminCommandRoot("ascending"));
        assertFalse(CommandUtil.isAdminCommandRoot("say asc"));
    }
}
