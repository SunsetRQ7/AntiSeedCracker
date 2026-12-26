package me.sunsetrqsv.antiseedcracker.tasks;

import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;
import me.sunsetrqsv.antiseedcracker.scheduler.CancelableTask;
import me.sunsetrqsv.antiseedcracker.scheduler.FoliaSchedulerUtil;

/**
 * Low-frequency read-only seed integrity watchdog scheduled on the global region thread
 * (never async) so {@code Server#getWorlds()} access is safe on Paper, Purpur, and Folia.
 */
public final class SeedIntegrityTask implements Runnable {

    public static final long PERIOD_TICKS = 1_200L; // 60 seconds

    private final AntiSeedCrackerPlugin plugin;
    private volatile CancelableTask handle;

    public SeedIntegrityTask(AntiSeedCrackerPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        stop();
        handle = FoliaSchedulerUtil.scheduleGlobalRepeating(
                plugin, this, PERIOD_TICKS, PERIOD_TICKS);
    }

    public void stop() {
        CancelableTask current = handle;
        if (current != null) {
            current.cancel();
            handle = null;
        }
    }

    @Override
    public void run() {
        if (plugin.getPluginConfig().isSeedIntegrityMonitorEnabled()) {
            plugin.getSeedIntegrityMonitor().check(plugin.getServer().getWorlds());
        }
    }
}
