package me.sunsetrqsv.antiseedcracker;

import com.github.retrooper.packetevents.PacketEvents;
import io.github.retrooper.packetevents.factory.spigot.SpigotPacketEventsBuilder;
import me.sunsetrqsv.antiseedcracker.audit.WorldConfigAuditor;
import me.sunsetrqsv.antiseedcracker.commands.AdminCommand;
import me.sunsetrqsv.antiseedcracker.config.ConfigMigrator;
import me.sunsetrqsv.antiseedcracker.config.PluginConfig;
import me.sunsetrqsv.antiseedcracker.database.DatabaseManager;
import me.sunsetrqsv.antiseedcracker.listeners.CommandProtectionListener;
import me.sunsetrqsv.antiseedcracker.listeners.EnchantmentRngProtector;
import me.sunsetrqsv.antiseedcracker.listeners.EndCityProtector;
import me.sunsetrqsv.antiseedcracker.listeners.EndSpikeProtector;
import me.sunsetrqsv.antiseedcracker.listeners.EyeOfEnderProtector;
import me.sunsetrqsv.antiseedcracker.listeners.LootTableRngProtector;
import me.sunsetrqsv.antiseedcracker.listeners.PlayerSessionListener;
import me.sunsetrqsv.antiseedcracker.listeners.SlimeChunkObfuscator;
import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor;
import me.sunsetrqsv.antiseedcracker.packets.EnchantmentPacketInterceptor;
import me.sunsetrqsv.antiseedcracker.packets.LoginPacketInterceptor;
import me.sunsetrqsv.antiseedcracker.packets.MapSeedInterceptor;
import me.sunsetrqsv.antiseedcracker.packets.RespawnPacketInterceptor;
import me.sunsetrqsv.antiseedcracker.scheduler.FoliaSchedulerUtil;
import me.sunsetrqsv.antiseedcracker.seed.SeedIntegrityMonitor;
import me.sunsetrqsv.antiseedcracker.seed.SeedManager;
import me.sunsetrqsv.antiseedcracker.tasks.SeedIntegrityTask;
import me.sunsetrqsv.antiseedcracker.util.PlatformUtil;
import me.sunsetrqsv.antiseedcracker.util.UpdateChecker;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bstats.bukkit.Metrics;
import org.bstats.charts.SimplePie;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.InputStream;
import java.util.Objects;

public final class AntiSeedCrackerPlugin extends JavaPlugin {

    private static final int    BSTATS_PLUGIN_ID = 32378;
    private static final String PERM_ALERTS      = "antiseedcracker.alerts";

    private volatile PluginConfig    pluginConfig;
    private volatile DatabaseManager databaseManager;
    private volatile UpdateChecker   updateChecker;
    private volatile String          lastAuditGrade = "UNAUDITED";

    private Metrics              metrics;
    private SeedManager          seedManager;
    private SeedIntegrityMonitor seedIntegrityMonitor;
    private SeedIntegrityTask    seedIntegrityTask;

    private PlayerSessionListener     playerSessionListener;
    private CommandProtectionListener commandProtectionListener;
    private EnchantmentRngProtector   enchantmentRngProtector;
    private LootTableRngProtector     lootTableRngProtector;
    private EyeOfEnderProtector       eyeOfEnderProtector;
    private EndSpikeProtector         endSpikeProtector;
    private EndCityProtector          endCityProtector;
    private SlimeChunkObfuscator      slimeChunkObfuscator;
    private StructureReconMonitor     structureReconMonitor;

    @Override
    public void onLoad() {
        PacketEvents.setAPI(SpigotPacketEventsBuilder.build(this));
        PacketEvents.getAPI().getSettings()
                .checkForUpdates(false)
                .reEncodeByDefault(false);
        PacketEvents.getAPI().load();
    }

    @Override
    public void onEnable() {
        getLogger().info("[AntiSeedCracker] Platform: " + PlatformUtil.name());

        saveDefaultConfig();
        try (InputStream defaults = getResource("config.yml")) {
            if (ConfigMigrator.migrateIfNeeded(new File(getDataFolder(), "config.yml"), defaults, getLogger())) {
                reloadConfig();
            }
        } catch (Exception ignored) { }
        pluginConfig = new PluginConfig(getConfig());

        seedManager = new SeedManager();
        seedIntegrityMonitor = new SeedIntegrityMonitor(getLogger());

        initDatabaseIfEnabled();
        initUpdateCheckerIfEnabled();

        seedIntegrityTask = new SeedIntegrityTask(this);
        seedIntegrityTask.start();

        PacketEvents.getAPI().getEventManager().registerListeners(
                new LoginPacketInterceptor(this),
                new RespawnPacketInterceptor(this),
                new MapSeedInterceptor(this),
                new EnchantmentPacketInterceptor(this)
        );
        PacketEvents.getAPI().init();

        registerListeners();

        AdminCommand adminCmd = new AdminCommand(this);
        Objects.requireNonNull(getCommand("asc")).setExecutor(adminCmd);
        Objects.requireNonNull(getCommand("asc")).setTabCompleter(adminCmd);

        for (Player player : getServer().getOnlinePlayers()) {
            playerSessionListener.initPlayer(player);
        }

        if (pluginConfig.isConfigAuditorEnabled() && pluginConfig.isConfigAuditorOnStartup()) {
            runStartupAuditAsync();
        }

        setupMetrics();

        getLogger().info("[AntiSeedCracker] Enabled v" + getPluginMeta().getVersion() + ".");
    }

    public File resolveServerRoot() {
        File data = getDataFolder().getAbsoluteFile();
        File pluginsDir = data.getParentFile();
        if (pluginsDir != null && pluginsDir.getParentFile() != null) {
            return pluginsDir.getParentFile();
        }
        return new File(".").getAbsoluteFile();
    }

    public void broadcastAlert(String message) {
        Component alert = Component.text("[", NamedTextColor.DARK_GRAY)
                .append(Component.text("ASC Alert", NamedTextColor.RED))
                .append(Component.text("] ", NamedTextColor.DARK_GRAY))
                .append(Component.text(message, NamedTextColor.YELLOW));
        for (Player staff : getServer().getOnlinePlayers()) {
            if (staff.hasPermission(PERM_ALERTS)) {
                FoliaSchedulerUtil.runForEntity(this, staff, () -> {
                    if (staff.isOnline()) staff.sendMessage(alert);
                });
            }
        }
    }

    private void runStartupAuditAsync() {
        File root = resolveServerRoot();
        FoliaSchedulerUtil.runAsync(this, () -> {
            WorldConfigAuditor.AuditReport report = WorldConfigAuditor.auditServerRoot(root);
            lastAuditGrade = report.grade();
            if (report.paperDualRandomBugRisk()) {
                getLogger().warning("[AntiSeedCracker] WARNING (Paper 26.4 bug #14587): Both "
                        + "structure-seeds and feature-seeds auto-randomizers are enabled simultaneously. "
                        + "Run '/asc audit' for the two-restart workaround.");
            }
            if (report.weakStringLevelSeed()) {
                getLogger().warning("[AntiSeedCracker] WARNING: server.properties 'level-seed' is a "
                        + "non-numeric string (collapses entropy from 64-bit to 32-bit String.hashCode).");
            }
            if (!report.structuresHardened() || !report.paperFeatureSeedsRandom()) {
                getLogger().warning("[AntiSeedCracker] Config audit grade: " + report.grade()
                        + " (structuresHardened=" + report.structuresHardened()
                        + ", featureSeedsRandom=" + report.paperFeatureSeedsRandom()
                        + "). Run '/asc audit' or '/asc generate-salts'.");
            } else {
                getLogger().info("[AntiSeedCracker] Config audit grade: " + report.grade() + ".");
            }
        });
    }

    private void initDatabaseIfEnabled() {
        if (!pluginConfig.isDatabaseEnabled()) return;
        try {
            DatabaseManager db = new DatabaseManager(getDataFolder(), getLogger());
            db.init();
            databaseManager = db;
            int maxDays = pluginConfig.getDatabaseMaxEventAgeDays();
            FoliaSchedulerUtil.runAsync(this, () -> db.pruneOldEvents(maxDays));
        } catch (Exception e) {
            getLogger().warning("[AntiSeedCracker] Audit log init failed ("
                    + e.getMessage() + ") - logging disabled.");
            databaseManager = null;
        }
    }

    private void initUpdateCheckerIfEnabled() {
        if (pluginConfig.isUpdateCheckerEnabled()) {
            UpdateChecker uc = new UpdateChecker(this, pluginConfig.getModrinthProjectId());
            updateChecker = uc;
            uc.checkAsync();
        } else {
            updateChecker = null;
        }
    }

    private void setupMetrics() {
        metrics = new Metrics(this, BSTATS_PLUGIN_ID);
        metrics.addCustomChart(new SimplePie("platform_type", PlatformUtil::name));
        metrics.addCustomChart(new SimplePie("stealth_mode",
                () -> pluginConfig.isStealthMode() ? "enabled" : "disabled"));
        metrics.addCustomChart(new SimplePie("audit_grade", () -> lastAuditGrade));
        metrics.addCustomChart(new SimplePie("enchantment_rng_enabled",
                () -> pluginConfig.isEnchantmentRngEnabled() ? "enabled" : "disabled"));
        metrics.addCustomChart(new SimplePie("loot_rng_enabled",
                () -> pluginConfig.isLootRngEnabled() ? "enabled" : "disabled"));
        metrics.addCustomChart(new SimplePie("structure_recon_monitor_enabled",
                () -> pluginConfig.isStructureReconMonitorEnabled() ? "enabled" : "disabled"));
    }

    @Override
    public void onDisable() {
        if (seedIntegrityTask != null) seedIntegrityTask.stop();
        unregisterListeners();
        if (PlatformUtil.IS_PAPER) {
            try {
                getServer().getGlobalRegionScheduler().cancelTasks(this);
                getServer().getAsyncScheduler().cancelTasks(this);
            } catch (Exception ignored) { }
        }
        if (databaseManager != null) databaseManager.close();
        if (metrics != null) {
            try {
                metrics.shutdown();
            } catch (Exception ignored) { }
        }
        try {
            PacketEvents.getAPI().terminate();
        } catch (Exception ignored) { }
        getLogger().info("[AntiSeedCracker] Disabled.");
    }

    public void reload() {
        if (seedIntegrityTask != null) seedIntegrityTask.stop();
        unregisterListeners();

        reloadConfig();
        pluginConfig = new PluginConfig(getConfig());

        if (pluginConfig.isDatabaseEnabled()) {
            if (databaseManager == null) {
                initDatabaseIfEnabled();
            } else {
                DatabaseManager currentDb = databaseManager;
                int maxDays = pluginConfig.getDatabaseMaxEventAgeDays();
                FoliaSchedulerUtil.runAsync(this, () -> currentDb.pruneOldEvents(maxDays));
            }
        } else if (databaseManager != null) {
            databaseManager.close();
            databaseManager = null;
        }

        initUpdateCheckerIfEnabled();
        registerListeners();

        if (seedIntegrityTask != null) seedIntegrityTask.start();

        for (Player player : getServer().getOnlinePlayers()) {
            playerSessionListener.initPlayer(player);
        }

        getLogger().info("[AntiSeedCracker] Reloaded.");
    }

    private void registerListeners() {
        PluginManager pm = getServer().getPluginManager();

        playerSessionListener     = new PlayerSessionListener(this);
        commandProtectionListener = new CommandProtectionListener(this);
        pm.registerEvents(playerSessionListener,     this);
        pm.registerEvents(commandProtectionListener, this);

        if (pluginConfig.isEnchantmentRngEnabled()) {
            enchantmentRngProtector = new EnchantmentRngProtector(this);
            pm.registerEvents(enchantmentRngProtector, this);
        }
        if (pluginConfig.isLootRngEnabled()) {
            lootTableRngProtector = new LootTableRngProtector(this);
            pm.registerEvents(lootTableRngProtector, this);
        }
        if (pluginConfig.isEyeOfEnderEnabled()) {
            eyeOfEnderProtector = new EyeOfEnderProtector(this);
            pm.registerEvents(eyeOfEnderProtector, this);
        }
        if (pluginConfig.isEndSpikesEnabled()) {
            endSpikeProtector = new EndSpikeProtector(this);
            pm.registerEvents(endSpikeProtector, this);
            getServer().getWorlds().forEach(endSpikeProtector::triggerModification);
        }
        if (pluginConfig.isEndCitiesEnabled()) {
            endCityProtector = new EndCityProtector(this);
            pm.registerEvents(endCityProtector, this);
        }
        if (pluginConfig.isSlimeChunkObfuscationEnabled()) {
            slimeChunkObfuscator = new SlimeChunkObfuscator(this);
            pm.registerEvents(slimeChunkObfuscator, this);
        }
        if (pluginConfig.isStructureReconMonitorEnabled()) {
            structureReconMonitor = new StructureReconMonitor(this);
            pm.registerEvents(structureReconMonitor, this);
        }
    }

    private void unregisterListeners() {
        if (playerSessionListener     != null) { playerSessionListener.unregister();     playerSessionListener     = null; }
        if (commandProtectionListener != null) { commandProtectionListener.unregister(); commandProtectionListener = null; }
        if (enchantmentRngProtector   != null) { enchantmentRngProtector.unregister();   enchantmentRngProtector   = null; }
        if (lootTableRngProtector     != null) { lootTableRngProtector.unregister();     lootTableRngProtector     = null; }
        if (eyeOfEnderProtector       != null) { eyeOfEnderProtector.unregister();       eyeOfEnderProtector       = null; }
        if (endSpikeProtector         != null) { endSpikeProtector.unregister();         endSpikeProtector         = null; }
        if (endCityProtector          != null) { endCityProtector.unregister();          endCityProtector          = null; }
        if (slimeChunkObfuscator      != null) { slimeChunkObfuscator.unregister();      slimeChunkObfuscator      = null; }
        if (structureReconMonitor     != null) { structureReconMonitor.unregister();     structureReconMonitor     = null; }
    }

    public PluginConfig              getPluginConfig()              { return pluginConfig; }
    public SeedManager               getSeedManager()               { return seedManager; }
    public SeedIntegrityMonitor      getSeedIntegrityMonitor()      { return seedIntegrityMonitor; }
    public StructureReconMonitor     getStructureReconMonitor()     { return structureReconMonitor; }
    public CommandProtectionListener getCommandProtectionListener() { return commandProtectionListener; }
    public EndSpikeProtector         getEndSpikeProtector()         { return endSpikeProtector; }
    public DatabaseManager           getDatabaseManager()           { return databaseManager; }
    public UpdateChecker             getUpdateChecker()             { return updateChecker; }
}
