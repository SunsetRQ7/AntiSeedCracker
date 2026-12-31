package me.sunsetrqsv.antiseedcracker.api;

import me.sunsetrqsv.antiseedcracker.api.event.ProtectionVerifiedEvent;
import me.sunsetrqsv.antiseedcracker.api.event.ReconAlertEvent;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier.CheckResult;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier.EvidenceSource;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier.Status;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier.VerificationReport;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the v6.0.0 Public Developer API contracts:
 * <ul>
 *   <li>Exhaustive Java 25 {@code sealed} {@link ProtectionOutcome} mapping across all 6 statuses.</li>
 *   <li>Java 25 JEP 513 Flexible Constructor Body pre-{@code super} validation on
 *       {@link ReconAlertEvent} and {@link ProtectionVerifiedEvent}.</li>
 *   <li>Cancellable contract and {@code HandlerList} compliance on custom Paper/Folia events.</li>
 * </ul>
 */
class ApiContractTest {

    @Test
    void protectionOutcomeMapsAllSixStatusesExhaustively() {
        for (Status status : Status.values()) {
            CheckResult check = new CheckResult("id_" + status.name(), "Label", status,
                    EvidenceSource.RUNTIME_PROBE, 15L, "summary");
            ProtectionOutcome outcome = ProtectionOutcome.from(check);

            String tag = switch (outcome) {
                case ProtectionOutcome.Passed p -> {
                    assertTrue(p.isHealthy());
                    yield "PASS";
                }
                case ProtectionOutcome.NativeProtected n -> {
                    assertTrue(n.isHealthy());
                    yield "PASS_NATIVE";
                }
                case ProtectionOutcome.Warning w -> {
                    assertFalse(w.isHealthy());
                    yield "WARNING";
                }
                case ProtectionOutcome.Failed f -> {
                    assertFalse(f.isHealthy());
                    yield "FAIL";
                }
                case ProtectionOutcome.OptInDisabled o -> {
                    assertFalse(o.isHealthy());
                    yield "OPT_IN";
                }
                case ProtectionOutcome.Unverified u -> {
                    assertFalse(u.isHealthy());
                    yield "UNVERIFIED";
                }
            };
            assertEquals(status.name(), tag);
            assertEquals(check.id(), outcome.id());
            assertEquals(check.durationMicros(), outcome.durationMicros());
        }
    }

    @Test
    void reconAlertEventValidatesBeforeSuperAndSupportsCancellation() {
        StructureReconMonitor.ReconEvaluation eval = StructureReconMonitor.evaluateVisits(List.of(), 0, 0);
        UUID playerId = UUID.randomUUID();

        ReconAlertEvent event = new ReconAlertEvent(playerId, "Alex", "world", 600, eval);
        assertFalse(event.isAsynchronous());
        assertFalse(event.isCancelled());
        assertEquals(playerId, event.getPlayerId());
        assertEquals("Alex", event.getPlayerName());
        assertEquals("world", event.getWorldName());
        assertEquals(600, event.getWindowSeconds());
        assertNotNull(event.getHandlers());
        assertEquals(ReconAlertEvent.getHandlerList(), event.getHandlers());

        event.setCancelled(true);
        assertTrue(event.isCancelled());

        assertThrows(NullPointerException.class,
                () -> new ReconAlertEvent(null, "Alex", "world", 600, eval));
        assertThrows(IllegalArgumentException.class,
                () -> new ReconAlertEvent(playerId, "Alex", "world", 0, eval));
    }

    @Test
    void protectionVerifiedEventRespectsAsyncFlagAndImmutability() {
        CheckResult check = new CheckResult("brigadier", "Brigadier", Status.PASS,
                EvidenceSource.RUNTIME_PROBE, 10L, "OK");
        VerificationReport report = new VerificationReport(List.of(check), 10L, 1, 1, 0, 0, 0);
        List<ProtectionOutcome> outcomes = List.of(ProtectionOutcome.from(check));

        ProtectionVerifiedEvent syncEvent = new ProtectionVerifiedEvent(report, outcomes, false);
        assertFalse(syncEvent.isAsynchronous());
        assertEquals(1, syncEvent.getOutcomes().size());
        assertInstanceOf(ProtectionOutcome.Passed.class, syncEvent.getOutcomes().get(0));
        assertEquals(ProtectionVerifiedEvent.getHandlerList(), syncEvent.getHandlers());

        ProtectionVerifiedEvent asyncEvent = new ProtectionVerifiedEvent(report, outcomes, true);
        assertTrue(asyncEvent.isAsynchronous());

        assertThrows(NullPointerException.class,
                () -> new ProtectionVerifiedEvent(null, outcomes, false));
        assertThrows(NullPointerException.class,
                () -> new ProtectionVerifiedEvent(report, null, false));
    }
}
