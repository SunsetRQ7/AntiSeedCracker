package me.sunsetrqsv.antiseedcracker.listeners;

import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDispenseLootEvent;
import org.bukkit.event.world.LootGenerateEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.security.SecureRandom;

/**
 * Shuffles generated loot order to defeat loot-table RNG seed crackers without altering any item
 * contents or quantities. Covers both chest/container generation (including chests broken with an
 * axe where {@code getInventoryHolder()} is {@code null}) and Trial Chambers Vault / Trial Spawner
 * drops via {@link BlockDispenseLootEvent}.
 */
public final class LootTableRngProtector implements Listener {

    private static final ThreadLocal<SecureRandom> RNG = ThreadLocal.withInitial(SecureRandom::new);

    private final AntiSeedCrackerPlugin plugin;

    public LootTableRngProtector(AntiSeedCrackerPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLootGenerate(LootGenerateEvent event) {
        if (!plugin.getPluginConfig().isLootRngEnabled()) return;
        if (event.isPlugin()) return;
        if (event.getLootTable() == null) return;

        List<ItemStack> loot = event.getLoot();
        if (loot == null || loot.size() <= 1) return;

        try {
            Collections.shuffle(loot, RNG.get());
        } catch (UnsupportedOperationException ignored) {
            List<ItemStack> mutable = new ArrayList<>(loot);
            Collections.shuffle(mutable, RNG.get());
            event.setLoot(mutable);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockDispenseLoot(BlockDispenseLootEvent event) {
        if (!plugin.getPluginConfig().isLootRngEnabled()) return;

        List<ItemStack> loot = event.getDispensedLoot();
        if (loot == null || loot.size() <= 1) return;

        try {
            Collections.shuffle(loot, RNG.get());
        } catch (UnsupportedOperationException ignored) {
            List<ItemStack> mutable = new ArrayList<>(loot);
            Collections.shuffle(mutable, RNG.get());
            event.setDispensedLoot(mutable);
        }
    }

    public void unregister() {
        HandlerList.unregisterAll(this);
    }
}
