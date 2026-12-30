package me.sunsetrqsv.antiseedcracker.scheduler;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import me.sunsetrqsv.antiseedcracker.util.PlatformUtil;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;

import java.util.concurrent.TimeUnit;

public final class FoliaSchedulerUtil {

    private FoliaSchedulerUtil() {}

    public static CancelableTask scheduleAsyncRepeating(Plugin plugin, Runnable task,
                                                        long initialDelayMs, long periodMs) {
        if (PlatformUtil.IS_PAPER) {
            return PaperSchedulerOps.scheduleAsyncRepeating(plugin, task, initialDelayMs, periodMs);
        }
        long delayTicks  = Math.max(1L, initialDelayMs / 50L);
        long periodTicks = Math.max(1L, periodMs / 50L);
        org.bukkit.scheduler.BukkitTask bt = plugin.getServer().getScheduler()
                .runTaskTimerAsynchronously(plugin, task, delayTicks, periodTicks);
        return bt::cancel;
    }

    public static void runAsync(Plugin plugin, Runnable task) {
        if (PlatformUtil.IS_PAPER) {
            PaperSchedulerOps.runAsync(plugin, task);
            return;
        }
        plugin.getServer().getScheduler().runTaskAsynchronously(plugin, task);
    }

    public static void runAtChunk(Plugin plugin, World world, int chunkX, int chunkZ, Runnable task) {
        if (PlatformUtil.IS_FOLIA) {
            PaperSchedulerOps.runAtChunk(plugin, world, chunkX, chunkZ, task);
            return;
        }
        if (PlatformUtil.IS_PAPER) {
            PaperSchedulerOps.runGlobal(plugin, task);
            return;
        }
        plugin.getServer().getScheduler().runTask(plugin, task);
    }

    public static void runAtChunkDelayed(Plugin plugin, World world, int chunkX, int chunkZ,
                                         Runnable task, long delayTicks) {
        long safeDelay = Math.max(1L, delayTicks);
        if (PlatformUtil.IS_FOLIA) {
            PaperSchedulerOps.runAtChunkDelayed(plugin, world, chunkX, chunkZ, task, safeDelay);
            return;
        }
        if (PlatformUtil.IS_PAPER) {
            PaperSchedulerOps.runGlobalDelayed(plugin, task, safeDelay);
            return;
        }
        plugin.getServer().getScheduler().runTaskLater(plugin, task, safeDelay);
    }

    public static void runAtLocation(Plugin plugin, Location location, Runnable task) {
        if (PlatformUtil.IS_FOLIA) {
            PaperSchedulerOps.runAtLocation(plugin, location, task);
            return;
        }
        if (PlatformUtil.IS_PAPER) {
            PaperSchedulerOps.runGlobal(plugin, task);
            return;
        }
        plugin.getServer().getScheduler().runTask(plugin, task);
    }

    public static void runForEntity(Plugin plugin, Entity entity, Runnable task) {
        if (PlatformUtil.IS_FOLIA) {
            PaperSchedulerOps.runForEntity(plugin, entity, task);
            return;
        }
        if (PlatformUtil.IS_PAPER) {
            PaperSchedulerOps.runGlobal(plugin, task);
            return;
        }
        plugin.getServer().getScheduler().runTask(plugin, task);
    }

    public static void runForEntityDelayed(Plugin plugin, Entity entity, Runnable task, long delayTicks) {
        long safeDelay = Math.max(1L, delayTicks);
        if (PlatformUtil.IS_FOLIA) {
            PaperSchedulerOps.runForEntityDelayed(plugin, entity, task, safeDelay);
            return;
        }
        if (PlatformUtil.IS_PAPER) {
            PaperSchedulerOps.runGlobalDelayed(plugin, task, safeDelay);
            return;
        }
        plugin.getServer().getScheduler().runTaskLater(plugin, task, safeDelay);
    }

    public static void runGlobal(Plugin plugin, Runnable task) {
        if (PlatformUtil.IS_PAPER) {
            PaperSchedulerOps.runGlobal(plugin, task);
            return;
        }
        plugin.getServer().getScheduler().runTask(plugin, task);
    }

    public static CancelableTask scheduleGlobalRepeating(Plugin plugin, Runnable task,
                                                         long initialDelayTicks, long periodTicks) {
        long safeInit = Math.max(1L, initialDelayTicks);
        long safePeriod = Math.max(1L, periodTicks);
        if (PlatformUtil.IS_PAPER) {
            return PaperSchedulerOps.scheduleGlobalRepeating(plugin, task, safeInit, safePeriod);
        }
        org.bukkit.scheduler.BukkitTask bt = plugin.getServer().getScheduler()
                .runTaskTimer(plugin, task, safeInit, safePeriod);
        return bt::cancel;
    }

    public static void cancelAllTasks(Plugin plugin) {
        if (PlatformUtil.IS_PAPER) {
            try {
                PaperSchedulerOps.cancelAll(plugin);
                return;
            } catch (Throwable ignored) { }
        }
        try {
            plugin.getServer().getScheduler().cancelTasks(plugin);
        } catch (Throwable ignored) { }
    }

    private static final class PaperSchedulerOps {
        static CancelableTask scheduleAsyncRepeating(Plugin plugin, Runnable task, long initMs, long periodMs) {
            ScheduledTask handle = plugin.getServer().getAsyncScheduler()
                    .runAtFixedRate(plugin, t -> task.run(), Math.max(1L, initMs), Math.max(1L, periodMs), TimeUnit.MILLISECONDS);
            return handle::cancel;
        }
        static void runAsync(Plugin plugin, Runnable task) {
            plugin.getServer().getAsyncScheduler().runNow(plugin, t -> task.run());
        }
        static void runAtChunk(Plugin plugin, World w, int cx, int cz, Runnable task) {
            plugin.getServer().getRegionScheduler().run(plugin, w, cx, cz, t -> task.run());
        }
        static void runAtChunkDelayed(Plugin plugin, World w, int cx, int cz, Runnable task, long delay) {
            plugin.getServer().getRegionScheduler().runDelayed(plugin, w, cx, cz, t -> task.run(), delay);
        }
        static void runAtLocation(Plugin plugin, Location loc, Runnable task) {
            plugin.getServer().getRegionScheduler().run(plugin, loc, t -> task.run());
        }
        static void runForEntity(Plugin plugin, Entity entity, Runnable task) {
            entity.getScheduler().run(plugin, t -> task.run(), null);
        }
        static void runForEntityDelayed(Plugin plugin, Entity entity, Runnable task, long delay) {
            entity.getScheduler().runDelayed(plugin, t -> task.run(), null, delay);
        }
        static void runGlobal(Plugin plugin, Runnable task) {
            plugin.getServer().getGlobalRegionScheduler().run(plugin, t -> task.run());
        }
        static void runGlobalDelayed(Plugin plugin, Runnable task, long delay) {
            plugin.getServer().getGlobalRegionScheduler().runDelayed(plugin, t -> task.run(), delay);
        }
        static CancelableTask scheduleGlobalRepeating(Plugin plugin, Runnable task, long init, long period) {
            ScheduledTask handle = plugin.getServer().getGlobalRegionScheduler()
                    .runAtFixedRate(plugin, t -> task.run(), init, period);
            return handle::cancel;
        }
        static void cancelAll(Plugin plugin) {
            plugin.getServer().getGlobalRegionScheduler().cancelTasks(plugin);
            plugin.getServer().getAsyncScheduler().cancelTasks(plugin);
        }
    }
}
