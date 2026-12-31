package me.sunsetrqsv.antiseedcracker.common;

import me.sunsetrqsv.antiseedcracker.config.CoreConfig;
import me.sunsetrqsv.antiseedcracker.database.DatabaseManager;
import me.sunsetrqsv.antiseedcracker.seed.SeedManager;

import java.util.logging.Logger;

/**
 * Minimal runtime surface exposed by every platform entrypoint (Bukkit/Spigot/Paper/Folia
 * and Sponge) to the shared {@code :common} Netty packet interceptors.
 */
public interface AntiSeedCrackerRuntime {

    CoreConfig getCoreConfig();

    SeedManager getSeedManager();

    DatabaseManager getDatabaseManager();

    Logger getLogger();
}
