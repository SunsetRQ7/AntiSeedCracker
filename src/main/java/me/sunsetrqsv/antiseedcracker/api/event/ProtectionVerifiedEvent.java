package me.sunsetrqsv.antiseedcracker.api.event;

import me.sunsetrqsv.antiseedcracker.api.ProtectionOutcome;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.List;
import java.util.Objects;

/**
 * Fired whenever AntiSeedCracker executes its live runtime protection verification suite
 * (either via {@code /asc verify} or {@link me.sunsetrqsv.antiseedcracker.api.AntiSeedCrackerAPI#verifyProtections()}).
 *
 * <p>Respects Paper and Folia threading contracts by passing explicit {@code isAsync} state to
 * {@link Event#Event(boolean)}.
 */
public final class ProtectionVerifiedEvent extends Event {

    private static final HandlerList HANDLER_LIST = new HandlerList();

    private final ProtectionVerifier.VerificationReport report;
    private final List<ProtectionOutcome> outcomes;

    public ProtectionVerifiedEvent(
            ProtectionVerifier.VerificationReport report,
            List<ProtectionOutcome> outcomes,
            boolean isAsync
    ) {
        // Java 25 Flexible Constructor Bodies (JEP 513): validate and copy before super(isAsync).
        Objects.requireNonNull(report, "report");
        List<ProtectionOutcome> immutableOutcomes = List.copyOf(Objects.requireNonNull(outcomes, "outcomes"));
        super(isAsync);
        this.report = report;
        this.outcomes = immutableOutcomes;
    }

    public ProtectionVerifier.VerificationReport getReport() {
        return report;
    }

    public List<ProtectionOutcome> getOutcomes() {
        return outcomes;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLER_LIST;
    }

    public static HandlerList getHandlerList() {
        return HANDLER_LIST;
    }
}
