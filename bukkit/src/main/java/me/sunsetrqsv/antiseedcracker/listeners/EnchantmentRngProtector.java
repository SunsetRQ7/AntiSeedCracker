package me.sunsetrqsv.antiseedcracker.listeners;

import com.destroystokyo.paper.event.player.PlayerPostRespawnEvent;
import me.sunsetrqsv.antiseedcracker.util.PlatformUtil;
import org.bukkit.event.player.PlayerRespawnEvent;
import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;
import me.sunsetrqsv.antiseedcracker.database.DatabaseManager;
import me.sunsetrqsv.antiseedcracker.scheduler.FoliaSchedulerUtil;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.enchantment.PrepareItemEnchantEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;

import java.security.SecureRandom;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Replaces vanilla Java LCG {@code xpSeed} progression with cryptographically independent
 * {@link SecureRandom} values on join, respawn, and every enchantment.
 *
 * <p>To defeat same-tick {@code AutoEnchant} packet macros that enchant and re-insert an item
 * within tick {@code T} before a 1-tick delayed task executes, {@link #pendingSeedRefresh}
 * triggers an immediate synchronous re-randomization on {@link PrepareItemEnchantEvent} while
 * keeping the 1-tick fallback task for normal Survival players.
 */
public final class EnchantmentRngProtector implements Listener {

    private static final ThreadLocal<SecureRandom> RNG = ThreadLocal.withInitial(SecureRandom::new);

    private static final boolean HAS_POST_RESPAWN =
            PlatformUtil.classExists("com.destroystokyo.paper.event.player.PlayerPostRespawnEvent");

    private final AntiSeedCrackerPlugin plugin;
    private final Set<UUID> pendingSeedRefresh = ConcurrentHashMap.newKeySet();
    private final Listener respawnBridge;

    public EnchantmentRngProtector(AntiSeedCrackerPlugin plugin) {
        this.plugin = plugin;
        this.respawnBridge = HAS_POST_RESPAWN ? new PaperPostRespawnBridge(this) : new BukkitRespawnBridge(this);
        plugin.getServer().getPluginManager().registerEvents(respawnBridge, plugin);
    }

    public void initPlayer(Player player) {
        if (player == null || !plugin.getPluginConfig().isEnchantmentRngEnabled()) return;
        player.setEnchantmentSeed(RNG.get().nextInt());
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerJoin(PlayerJoinEvent event) {
        initPlayer(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerChangedWorld(PlayerChangedWorldEvent event) {
        initPlayer(event.getPlayer());
    }

    void handlePostRespawn(Player player) {
        if (player == null || !player.isOnline() || !plugin.getPluginConfig().isEnchantmentRngEnabled()) return;
        player.setEnchantmentSeed(RNG.get().nextInt());
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (!plugin.getPluginConfig().isEnchantmentRngEnabled()) return;
        if (event.getInventory().getType() != InventoryType.ENCHANTING) return;
        if (event.getPlayer() instanceof Player player && pendingSeedRefresh.remove(player.getUniqueId())) {
            player.setEnchantmentSeed(RNG.get().nextInt());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPrepareItemEnchant(PrepareItemEnchantEvent event) {
        if (!plugin.getPluginConfig().isEnchantmentRngEnabled()) return;
        Player player = event.getEnchanter();
        if (player == null) return;
        if (pendingSeedRefresh.remove(player.getUniqueId())) {
            player.setEnchantmentSeed(RNG.get().nextInt());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEnchantItem(EnchantItemEvent event) {
        if (!plugin.getPluginConfig().isEnchantmentRngEnabled()) return;

        Player player = event.getEnchanter();
        if (player == null) return;

        UUID uuid = player.getUniqueId();
        pendingSeedRefresh.add(uuid);

        // Schedule 1 tick later so vanilla onEnchantmentPerformed does not overwrite the new seed.
        int nextSeed = RNG.get().nextInt();
        FoliaSchedulerUtil.runForEntityDelayed(plugin, player, () -> {
            if (pendingSeedRefresh.remove(uuid)
                    && player.isOnline()
                    && plugin.getPluginConfig().isEnchantmentRngEnabled()) {
                player.setEnchantmentSeed(nextSeed);
            }
        }, 1L);

        DatabaseManager db = plugin.getDatabaseManager();
        if (db != null && plugin.getPluginConfig().isDatabaseLogEvents()) {
            db.logEvent(DatabaseManager.EventType.ENCHANT_RNG_RANDOMIZED,
                    uuid.toString(),
                    player.getName(),
                    player.getWorld().getName(),
                    "Post-enchant XP seed re-randomized via ThreadLocal SecureRandom");
        }
    }

    public void removePlayer(UUID uuid) {
        if (uuid != null) {
            pendingSeedRefresh.remove(uuid);
        }
    }

    public void unregister() {
        pendingSeedRefresh.clear();
        HandlerList.unregisterAll(this);
        if (respawnBridge != null) {
            HandlerList.unregisterAll(respawnBridge);
        }
    }

    private static final class PaperPostRespawnBridge implements Listener {
        private final EnchantmentRngProtector owner;

        PaperPostRespawnBridge(EnchantmentRngProtector owner) {
            this.owner = owner;
        }

        @EventHandler(priority = EventPriority.HIGHEST)
        public void onPlayerPostRespawn(PlayerPostRespawnEvent event) {
            owner.handlePostRespawn(event.getPlayer());
        }
    }

    private static final class BukkitRespawnBridge implements Listener {
        private final EnchantmentRngProtector owner;

        BukkitRespawnBridge(EnchantmentRngProtector owner) {
            this.owner = owner;
        }

        @EventHandler(priority = EventPriority.MONITOR)
        public void onPlayerRespawn(PlayerRespawnEvent event) {
            Player player = event.getPlayer();
            FoliaSchedulerUtil.runForEntityDelayed(owner.plugin, player,
                    () -> owner.handlePostRespawn(player), 1L);
        }
    }
}
