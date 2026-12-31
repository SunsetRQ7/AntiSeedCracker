package me.sunsetrqsv.antiseedcracker.api;

import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier;

import java.util.Objects;

/**
 * Exhaustive Java 25 {@code sealed} domain model representing the runtime verification outcome
 * of a single AntiSeedCracker protection layer.
 *
 * <p>Downstream plugins can switch exhaustively over {@code ProtectionOutcome} without a
 * {@code default} branch:
 * <pre>{@code
 * switch (outcome) {
 *     case ProtectionOutcome.Passed p          -> ...
 *     case ProtectionOutcome.NativeProtected n -> ...
 *     case ProtectionOutcome.Warning w         -> ...
 *     case ProtectionOutcome.Failed f          -> ...
 *     case ProtectionOutcome.OptInDisabled o   -> ...
 *     case ProtectionOutcome.Unverified u      -> ...
 * }
 * }</pre>
 */
public sealed interface ProtectionOutcome
        permits ProtectionOutcome.Passed,
                ProtectionOutcome.NativeProtected,
                ProtectionOutcome.Warning,
                ProtectionOutcome.Failed,
                ProtectionOutcome.OptInDisabled,
                ProtectionOutcome.Unverified {

    String id();

    String label();

    ProtectionVerifier.EvidenceSource evidenceSource();

    long durationMicros();

    String summary();

    default boolean isHealthy() {
        return this instanceof Passed || this instanceof NativeProtected;
    }

    record Passed(
            String id,
            String label,
            ProtectionVerifier.EvidenceSource evidenceSource,
            long durationMicros,
            String summary
    ) implements ProtectionOutcome {}

    record NativeProtected(
            String id,
            String label,
            ProtectionVerifier.EvidenceSource evidenceSource,
            long durationMicros,
            String summary
    ) implements ProtectionOutcome {}

    record Warning(
            String id,
            String label,
            ProtectionVerifier.EvidenceSource evidenceSource,
            long durationMicros,
            String summary
    ) implements ProtectionOutcome {}

    record Failed(
            String id,
            String label,
            ProtectionVerifier.EvidenceSource evidenceSource,
            long durationMicros,
            String summary
    ) implements ProtectionOutcome {}

    record OptInDisabled(
            String id,
            String label,
            ProtectionVerifier.EvidenceSource evidenceSource,
            long durationMicros,
            String summary
    ) implements ProtectionOutcome {}

    record Unverified(
            String id,
            String label,
            ProtectionVerifier.EvidenceSource evidenceSource,
            long durationMicros,
            String summary
    ) implements ProtectionOutcome {}

    /**
     * Converts a {@link ProtectionVerifier.CheckResult} into its corresponding sealed
     * {@link ProtectionOutcome} subtype.
     */
    static ProtectionOutcome from(ProtectionVerifier.CheckResult result) {
        Objects.requireNonNull(result, "result");
        return switch (result.status()) {
            case PASS -> new Passed(
                    result.id(), result.label(), result.evidenceSource(),
                    result.durationMicros(), result.summary());
            case PASS_NATIVE -> new NativeProtected(
                    result.id(), result.label(), result.evidenceSource(),
                    result.durationMicros(), result.summary());
            case WARNING -> new Warning(
                    result.id(), result.label(), result.evidenceSource(),
                    result.durationMicros(), result.summary());
            case FAIL -> new Failed(
                    result.id(), result.label(), result.evidenceSource(),
                    result.durationMicros(), result.summary());
            case OPT_IN -> new OptInDisabled(
                    result.id(), result.label(), result.evidenceSource(),
                    result.durationMicros(), result.summary());
            case UNVERIFIED -> new Unverified(
                    result.id(), result.label(), result.evidenceSource(),
                    result.durationMicros(), result.summary());
        };
    }
}
