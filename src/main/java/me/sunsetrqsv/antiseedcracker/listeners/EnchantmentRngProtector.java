package me.sunsetrqsv.antiseedcracker.listeners;

import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;
import me.sunsetrqsv.antiseedcracker.database.DatabaseManager;
import me.sunsetrqsv.antiseedcracker.scheduler.FoliaSchedulerUtil;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.player.PlayerJoinEvent;

import java.security.SecureRandom;

public final class EnchantmentRngProtector implements Listener {

    private static final SecureRandom RNG = new SecureRandom();

    private final AntiSeedCrackerPlugin plugin;

    public EnchantmentRngProtector(AntiSeedCrackerPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerJoin(PlayerJoinEvent event) {
        if (!plugin.getPluginConfig().isEnchantmentRngEnabled()) return;
        event.getPlayer().setEnchantmentSeed(RNG.nextInt());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEnchantItem(EnchantItemEvent event) {
        if (!plugin.getPluginConfig().isEnchantmentRngEnabled()) return;

        Player player = event.getEnchanter();
        if (player == null) return;

        // Schedule 1 tick later so vanilla onEnchantmentPerformed does not overwrite the new seed.
        int nextSeed = RNG.nextInt();
        FoliaSchedulerUtil.runForEntityDelayed(plugin, player, () -> {
            if (player.isOnline()) {
                player.setEnchantmentSeed(nextSeed);
            }
        }, 1L);

        DatabaseManager db = plugin.getDatabaseManager();
        if (db != null && plugin.getPluginConfig().isDatabaseLogEvents()) {
            db.logEvent(DatabaseManager.EventType.ENCHANT_RNG_RANDOMIZED,
                    player.getUniqueId().toString(),
                    player.getName(),
                    player.getWorld().getName(),
                    "Post-enchant XP seed re-randomized via SecureRandom");
        }
    }

    public void unregister() {
        HandlerList.unregisterAll(this);
    }
}
