package me.sunsetrqsv.antiseedcracker.api;

import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;
import me.sunsetrqsv.antiseedcracker.util.PlatformUtil;
import me.sunsetrqsv.antiseedcracker.api.event.ProtectionVerifiedEvent;
import me.sunsetrqsv.antiseedcracker.audit.WorldConfigAuditor;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor;
import me.sunsetrqsv.antiseedcracker.packets.EnchantmentPacketInterceptor;
import me.sunsetrqsv.antiseedcracker.packets.GlobalSoundCoordInterceptor;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Default {@link AntiSeedCrackerAPI} implementation registered with Bukkit's
 * {@code ServicesManager} during plugin enable and unregistered cleanly on disable.
 */
public final class AntiSeedCrackerService implements AntiSeedCrackerAPI {

    private final AntiSeedCrackerPlugin plugin;
    private final ThreadLocal<Boolean> firingVerifiedEvent = ThreadLocal.withInitial(() -> Boolean.FALSE);

    public AntiSeedCrackerService(AntiSeedCrackerPlugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
    }

    @Override
    public String getPluginVersion() {
        return PlatformUtil.getPluginVersion(plugin);
    }

    @Override
    public boolean isPacketEventsReady() {
        return plugin.isPacketEventsInitialized();
    }

    @Override
    public ProtectionVerifier.VerificationReport verifyProtections() {
        ProtectionVerifier.VerificationReport report = ProtectionVerifier.verifyLive(plugin);
        List<ProtectionOutcome> outcomes = report.checks().stream()
                .map(ProtectionOutcome::from)
                .toList();
        if (!Boolean.TRUE.equals(firingVerifiedEvent.get())) {
            firingVerifiedEvent.set(Boolean.TRUE);
            try {
                boolean async = !plugin.getServer().isPrimaryThread();
                plugin.getServer().getPluginManager()
                        .callEvent(new ProtectionVerifiedEvent(report, outcomes, async));
            } finally {
                firingVerifiedEvent.remove();
            }
        }
        return report;
    }

    @Override
    public Optional<StructureReconMonitor.PlayerInspectSnapshot> inspectPlayer(UUID playerId) {
        StructureReconMonitor monitor = plugin.getStructureReconMonitor();
        if (monitor == null || playerId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(monitor.inspectPlayer(playerId, null));
    }

    @Override
    public Optional<StructureReconMonitor.PlayerInspectSnapshot> inspectPlayerByName(String playerName) {
        StructureReconMonitor monitor = plugin.getStructureReconMonitor();
        if (monitor == null || playerName == null || playerName.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(monitor.inspectPlayer(null, playerName));
    }

    @Override
    public Optional<WorldConfigAuditor.AuditReport> getLastAuditReport() {
        return Optional.ofNullable(plugin.getLastAuditReport());
    }

    @Override
    public long getMaskedEnchantmentPacketCount() {
        EnchantmentPacketInterceptor interceptor = plugin.getEnchantmentPacketInterceptor();
        return interceptor != null ? interceptor.getMaskedPacketCount() : 0L;
    }

    @Override
    public long getSpoofedGlobalSoundPacketCount() {
        GlobalSoundCoordInterceptor interceptor = plugin.getGlobalSoundCoordInterceptor();
        return interceptor != null ? interceptor.getSpoofedPacketCount() : 0L;
    }
}
