package me.sunsetrqsv.antiseedcracker.api;

import me.sunsetrqsv.antiseedcracker.audit.WorldConfigAuditor;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier;
import org.bukkit.Bukkit;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Public, thread-safe Developer API registered with Paper/Folia's {@code ServicesManager}.
 *
 * <p>External moderation, webhook, anti-cheat, or dashboard plugins can retrieve the active
 * instance without coupling to {@code AntiSeedCrackerPlugin} internals:
 * <pre>{@code
 * AntiSeedCrackerAPI.getService().ifPresent(api -> {
 *     List<ProtectionOutcome> outcomes = api.verifyProtectionOutcomes();
 *     // ...
 * });
 * }</pre>
 */
public interface AntiSeedCrackerAPI {

    /** Returns the installed AntiSeedCracker plugin version string. */
    String getPluginVersion();

    /** Returns {@code true} if the shaded PacketEvents pipeline is initialized and active. */
    boolean isPacketEventsReady();

    /**
     * Runs all 8 non-destructive runtime probes ({@code <5ms} budget) and returns the
     * immutable verification report.
     */
    ProtectionVerifier.VerificationReport verifyProtections();

    /**
     * Runs all 8 non-destructive runtime probes and maps each check into the exhaustive
     * Java 25 {@link ProtectionOutcome} sealed hierarchy.
     */
    default List<ProtectionOutcome> verifyProtectionOutcomes() {
        return verifyProtections().checks().stream()
                .map(ProtectionOutcome::from)
                .toList();
    }

    /**
     * Returns the latest Folia-safe Recon Intelligence 2.0 inspection snapshot for the given
     * player UUID, if available.
     */
    Optional<StructureReconMonitor.PlayerInspectSnapshot> inspectPlayer(UUID playerId);

    /**
     * Returns the latest Folia-safe Recon Intelligence 2.0 inspection snapshot matching the
     * given player name (case-insensitive), if available.
     */
    Optional<StructureReconMonitor.PlayerInspectSnapshot> inspectPlayerByName(String playerName);

    /** Returns the most recent asynchronous Paper/Spigot/worldgen config audit report, if run. */
    Optional<WorldConfigAuditor.AuditReport> getLastAuditReport();

    /** Returns the cumulative count of Netty enchanting property-3 packets masked since boot. */
    long getMaskedEnchantmentPacketCount();

    /** Returns the cumulative count of global sound / distant thunder packets masked since boot. */
    long getSpoofedGlobalSoundPacketCount();

    /**
     * Convenience lookup against Bukkit's {@code ServicesManager}.
     *
     * @return the registered {@link AntiSeedCrackerAPI} service, or {@link Optional#empty()}
     *         if AntiSeedCracker is not enabled.
     */
    static Optional<AntiSeedCrackerAPI> getService() {
        var server = Bukkit.getServer();
        if (server == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(server.getServicesManager().load(AntiSeedCrackerAPI.class));
    }
}
