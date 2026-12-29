package me.sunsetrqsv.antiseedcracker.listeners;

import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;
import me.sunsetrqsv.antiseedcracker.database.DatabaseManager;
import me.sunsetrqsv.antiseedcracker.scheduler.FoliaSchedulerUtil;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.EnderSignal;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.util.Vector;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

public final class EyeOfEnderProtector implements Listener {

    private static final double EYE_JITTER_RADIANS = Math.toRadians(8.0);

    private final AntiSeedCrackerPlugin plugin;

    public EyeOfEnderProtector(AntiSeedCrackerPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEyeLaunch(ProjectileLaunchEvent event) {
        if (!plugin.getPluginConfig().isEyeOfEnderEnabled()) return;
        if (!(event.getEntity() instanceof EnderSignal eye)) return;

        World world = eye.getWorld();
        if (!plugin.getPluginConfig().getEyeOfEnderWorlds().contains(world.getName())) return;

        Player shooterPlayer = (event.getEntity().getShooter() instanceof Player p) ? p : null;
        if (shooterPlayer != null && shooterPlayer.hasPermission("antiseedcracker.bypass.eye")) return;
        UUID shooterUUID = shooterPlayer != null ? shooterPlayer.getUniqueId() : null;

        int min = plugin.getPluginConfig().getFakeStrongholdMinDist();
        int max = plugin.getPluginConfig().getFakeStrongholdMaxDist();
        Location eyeLoc = eye.getLocation();

        int[] fakeXyz = plugin.getSeedManager().deriveDeterministicFakeStronghold(
                world.getUID(),
                eyeLoc.getBlockX(),
                eyeLoc.getBlockZ(),
                world.getMinHeight(),
                world.getMaxHeight(),
                min,
                max
        );

        final int targetX = fakeXyz[0];
        final int finalY  = fakeXyz[1];
        final int targetZ = fakeXyz[2];

        try {
            applyRedirect(eye, world, targetX, finalY, targetZ);

            DatabaseManager db = plugin.getDatabaseManager();
            if (db != null && plugin.getPluginConfig().isDatabaseLogEvents() && shooterPlayer != null) {
                db.logEvent(DatabaseManager.EventType.EYE_REDIRECTED,
                        shooterUUID.toString(),
                        shooterPlayer.getName(),
                        world.getName(),
                        "Redirected to fake stronghold [" + targetX + ", " + targetZ + "]");
            }
        } catch (Exception e) {
            FoliaSchedulerUtil.runForEntity(plugin, eye, () -> {
                if (!eye.isValid()) return;
                try {
                    applyRedirect(eye, world, targetX, finalY, targetZ);
                } catch (Exception ignored) { }
            });
        }
    }

    private static void applyRedirect(EnderSignal eye, World world,
                                      int targetX, int targetY, int targetZ) {
        Location eyeLoc = eye.getLocation();
        double dx = (targetX + 0.5) - eyeLoc.getX();
        double dz = (targetZ + 0.5) - eyeLoc.getZ();
        double distTarget = Math.sqrt(dx * dx + dz * dz);

        if (distTarget >= 1.0) {
            double speed = eye.getVelocity().length();
            if (speed < 0.01) speed = 0.3;

            double ndx = dx / distTarget;
            double ndz = dz / distTarget;
            double jitter = (ThreadLocalRandom.current().nextDouble() * 2.0 - 1.0) * EYE_JITTER_RADIANS;
            double cos = Math.cos(jitter);
            double sin = Math.sin(jitter);

            eye.setVelocity(new Vector(
                    (ndx * cos - ndz * sin) * speed,
                    eye.getVelocity().getY(),
                    (ndx * sin + ndz * cos) * speed
            ));
        }

        // Paper 2-arg overload (update=false) preserves vanilla shatter probability and despawn timer.
        eye.setTargetLocation(new Location(world, targetX + 0.5, targetY, targetZ + 0.5), false);
    }

    public void unregister() {
        HandlerList.unregisterAll(this);
    }
}
