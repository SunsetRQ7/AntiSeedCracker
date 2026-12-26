package me.sunsetrqsv.antiseedcracker.listeners;

import me.sunsetrqsv.antiseedcracker.AntiSeedCrackerPlugin;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.world.LootGenerateEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

public final class LootTableRngProtector implements Listener {

    private final AntiSeedCrackerPlugin plugin;

    public LootTableRngProtector(AntiSeedCrackerPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLootGenerate(LootGenerateEvent event) {
        if (!plugin.getPluginConfig().isLootRngEnabled()) return;
        if (event.isPlugin()) return;
        if (event.getInventoryHolder() == null || event.getLootTable() == null) return;

        List<ItemStack> loot = event.getLoot();
        if (loot == null || loot.size() <= 1) return;

        try {
            Collections.shuffle(loot, ThreadLocalRandom.current());
        } catch (UnsupportedOperationException ignored) {
            List<ItemStack> mutable = new ArrayList<>(loot);
            Collections.shuffle(mutable, ThreadLocalRandom.current());
            event.setLoot(mutable);
        }
    }

    public void unregister() {
        HandlerList.unregisterAll(this);
    }
}
