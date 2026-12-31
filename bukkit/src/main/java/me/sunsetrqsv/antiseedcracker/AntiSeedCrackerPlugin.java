package me.sunsetrqsv.antiseedcracker;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerCommon;
import io.github.retrooper.packetevents.factory.spigot.SpigotPacketEventsBuilder;
import me.sunsetrqsv.antiseedcracker.api.AntiSeedCrackerAPI;
import me.sunsetrqsv.antiseedcracker.api.AntiSeedCrackerService;
import me.sunsetrqsv.antiseedcracker.audit.WorldConfigAuditor;
import me.sunsetrqsv.antiseedcracker.commands.AdminCommand;
import me.sunsetrqsv.antiseedcracker.common.AntiSeedCrackerRuntime;
import me.sunsetrqsv.antiseedcracker.config.CoreConfig;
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
import me.sunsetrqsv.antiseedcracker.packets.AntiEspInterceptor;
import me.sunsetrqsv.antiseedcracker.packets.EnchantmentPacketInterceptor;
import me.sunsetrqsv.antiseedcracker.packets.GlobalSoundCoordInterceptor;
import me.sunsetrqsv.antiseedcracker.packets.LoginPacketInterceptor;
import me.sunsetrqsv.antiseedcracker.packets.MapSeedInterceptor;
import me.sunsetrqsv.antiseedcracker.packets.RespawnPacketInterceptor;
import me.sunsetrqsv.antiseedcracker.ui.ChatTheme;
import me.sunsetrqsv.antiseedcracker.report.DiagnosticReportGenerator;
import me.sunsetrqsv.antiseedcracker.scheduler.FoliaSchedulerUtil;
import me.sunsetrqsv.antiseedcracker.seed.SeedIntegrityMonitor;
import me.sunsetrqsv.antiseedcracker.seed.SeedManager;
import me.sunsetrqsv.antiseedcracker.tasks.SeedIntegrityTask;
import me.sunsetrqsv.antiseedcracker.util.McVersionUtil;
import me.sunsetrqsv.antiseedcracker.util.PlatformUtil;
import me.sunsetrqsv.antiseedcracker.util.UpdateChecker;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bstats.bukkit.Metrics;
import org.bstats.charts.SimplePie;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class AntiSeedCrackerPlugin extends JavaPlugin implements AntiSeedCrackerRuntime {

    private static final int    BSTATS_PLUGIN_ID             = 32378;
    private static final String PERM_ALERTS                  = "antiseedcracker.alerts";
    private static final long   UPDATE_CHECK_MIN_INTERVAL_MS = 10L * 60L * 1000L;

    private final Object reloadLock = new Object();
    private final DiagnosticReportGenerator diagnosticReportGenerator = new DiagnosticReportGenerator();

    private volatile PluginConfig                   pluginConfig;
    private volatile DatabaseManager                databaseManager;
    private volatile UpdateChecker                  updateChecker;
    private volatile WorldConfigAuditor.AuditReport lastAuditReport;
    private volatile String                         lastAuditGrade = "UNAUDITED";
    private volatile McVersionUtil.ServerEraProfile eraProfile = McVersionUtil.detectProfile(null);
    private volatile boolean                        packetEventsInitialized = false;
    private volatile boolean                        disabling = false;
    private volatile long                           lastUpdateCheckMs = 0L;

    private final List<PacketListenerCommon> packetListeners = new ArrayList<>();
    private final java.util.Set<DatabaseManager> pendingClosingDatabases = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private AntiSeedCrackerAPI           apiService;
    private Metrics                      metrics;
    private SeedManager                  seedManager;
    private SeedIntegrityMonitor         seedIntegrityMonitor;
    private SeedIntegrityTask            seedIntegrityTask;
    private EnchantmentPacketInterceptor enchantmentPacketInterceptor;
    private GlobalSoundCoordInterceptor  globalSoundCoordInterceptor;
    private MapSeedInterceptor           mapSeedInterceptor;
    private AntiEspInterceptor           antiEspInterceptor;

    private volatile PlayerSessionListener     playerSessionListener;
    private volatile CommandProtectionListener commandProtectionListener;
    private volatile EnchantmentRngProtector   enchantmentRngProtector;
    private volatile LootTableRngProtector     lootTableRngProtector;
    private volatile EyeOfEnderProtector       eyeOfEnderProtector;
    private volatile EndSpikeProtector         endSpikeProtector;
    private volatile EndCityProtector          endCityProtector;
    private volatile SlimeChunkObfuscator      slimeChunkObfuscator;
    private volatile StructureReconMonitor     structureReconMonitor;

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
        this.eraProfile = McVersionUtil.detectProfile(PlatformUtil.getMinecraftVersion());
        getLogger().info("Platform: " + PlatformUtil.name() + " | " + eraProfile.summary());

        saveDefaultConfig();
        try (InputStream defaults = getResource("config.yml")) {
            if (ConfigMigrator.migrateIfNeeded(new File(getDataFolder(), "config.yml"), defaults, getLogger())) {
                reloadConfig();
            }
        } catch (Exception e) {
            getLogger().warning("Config migration failed: " + e.getMessage());
        }
        pluginConfig = new PluginConfig(getConfig());

        seedManager = new SeedManager(getDataFolder(), getLogger());
        seedIntegrityMonitor = new SeedIntegrityMonitor(getLogger());

        initDatabaseIfEnabled();
        initUpdateCheckerIfEnabled();

        seedIntegrityTask = new SeedIntegrityTask(this);
        seedIntegrityTask.start();

        enchantmentPacketInterceptor = new EnchantmentPacketInterceptor(this);
        globalSoundCoordInterceptor  = new GlobalSoundCoordInterceptor(this);
        mapSeedInterceptor           = new MapSeedInterceptor(this);
        antiEspInterceptor           = new AntiEspInterceptor(this);
        var eventManager = PacketEvents.getAPI().getEventManager();
        packetListeners.add(eventManager.registerListener(new LoginPacketInterceptor(this)));
        packetListeners.add(eventManager.registerListener(new RespawnPacketInterceptor(this)));
        packetListeners.add(eventManager.registerListener(mapSeedInterceptor));
        packetListeners.add(eventManager.registerListener(enchantmentPacketInterceptor));
        packetListeners.add(eventManager.registerListener(globalSoundCoordInterceptor));
        packetListeners.add(eventManager.registerListener(antiEspInterceptor));
        try {
            PacketEvents.getAPI().init();
            packetEventsInitialized = true;
        } catch (Throwable t) {
            packetEventsInitialized = true; // ensure terminate/unregister runs cleanly in onDisable
            throw t;
        }

        registerListeners();

        AdminCommand adminCmd = new AdminCommand(this);
        Objects.requireNonNull(getCommand("asc")).setExecutor(adminCmd);
        Objects.requireNonNull(getCommand("asc")).setTabCompleter(adminCmd);

        initOnlinePlayersRegionSafe();

        if (pluginConfig.isConfigAuditorEnabled() && pluginConfig.isConfigAuditorOnStartup()) {
            runStartupAuditAsync();
        }

        apiService = new AntiSeedCrackerService(this);
        getServer().getServicesManager().register(
                AntiSeedCrackerAPI.class, apiService, this, ServicePriority.Normal);

        setupMetrics();

        getLogger().info("Enabled v" + PlatformUtil.getPluginVersion(this) + ".");
    }

    private void initOnlinePlayersRegionSafe() {
        PlayerSessionListener sessionListener = this.playerSessionListener;
        if (sessionListener == null) return;
        for (Player player : getServer().getOnlinePlayers()) {
            FoliaSchedulerUtil.runForEntity(this, player, () -> {
                if (player.isOnline() && sessionListener == this.playerSessionListener) {
                    sessionListener.initPlayer(player);
                    EnchantmentRngProtector enchantProtector = this.enchantmentRngProtector;
                    if (enchantProtector != null) {
                        enchantProtector.initPlayer(player);
                    }
                }
            });
        }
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
        Component alert = Component.empty()
                .append(ChatTheme.prefix())
                .append(Component.text("▲ ", ChatTheme.FAIL))
                .append(Component.text(message, ChatTheme.WARN));
        broadcastComponentAlert(alert);
    }

    public void broadcastReconAlert(String playerName, String summary) {
        Component alert = Component.empty()
                .append(ChatTheme.prefix())
                .append(Component.text("▲ Recon ", ChatTheme.FAIL))
                .append(Component.text(summary + " ", ChatTheme.WARN))
                .append(ChatTheme.runButton("Inspect", "/asc inspect " + playerName,
                        "Click to run /asc inspect " + playerName, ChatTheme.BRAND));
        broadcastComponentAlert(alert);
    }

    private void broadcastComponentAlert(Component alert) {
        for (Player staff : getServer().getOnlinePlayers()) {
            if (staff.hasPermission(PERM_ALERTS)) {
                FoliaSchedulerUtil.runForEntity(this, staff, () -> {
                    if (staff.isOnline()) ChatTheme.send(staff, alert);
                });
            }
        }
    }

    private void runStartupAuditAsync() {
        File root = resolveServerRoot();
        FoliaSchedulerUtil.runAsync(this, () -> {
            WorldConfigAuditor.AuditReport report = WorldConfigAuditor.auditServerRoot(root, PlatformUtil.getMinecraftVersion());
            setLastAuditReport(report);
            if (report.paperDualRandomBugRisk()) {
                getLogger().warning("Paper 26.4 dual-randomizer risk (#14587) detected — run '/asc audit'.");
            }
            boolean hasFindings = !report.structuresHardened()
                    || !report.paperFeatureSeedsRandom()
                    || report.weakStringLevelSeed()
                    || report.exposedPaperSlimeSeed()
                    || report.paperSanitizerBypassRisk();
            getLogger().info("Config audit grade: " + report.grade()
                    + (hasFindings ? " — run '/asc audit' for details." : "."));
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
            getLogger().warning("Audit log init failed ("
                    + e.getMessage() + ") - logging disabled.");
            databaseManager = null;
        }
    }

    private void initUpdateCheckerIfEnabled() {
        if (pluginConfig.isUpdateCheckerEnabled()) {
            String targetProjectId = pluginConfig.getModrinthProjectId();
            UpdateChecker existing = updateChecker;
            long now = System.currentTimeMillis();
            if (existing != null
                    && Objects.equals(existing.getProjectId(), targetProjectId)
                    && (now - lastUpdateCheckMs) < UPDATE_CHECK_MIN_INTERVAL_MS) {
                return;
            }
            UpdateChecker uc = new UpdateChecker(this, targetProjectId);
            updateChecker = uc;
            lastUpdateCheckMs = now;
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
        disabling = true;
        synchronized (reloadLock) {
            if (apiService != null) {
                getServer().getServicesManager().unregister(AntiSeedCrackerAPI.class, apiService);
                apiService = null;
            }
            if (seedIntegrityTask != null) seedIntegrityTask.stop();
            unregisterListeners();
            if (enchantmentPacketInterceptor != null) {
                enchantmentPacketInterceptor.clearAll();
            }
            if (globalSoundCoordInterceptor != null) {
                globalSoundCoordInterceptor.clearAll();
            }
            if (mapSeedInterceptor != null) {
                mapSeedInterceptor.clearTrackedMapIds();
            }
            if (antiEspInterceptor != null) {
                antiEspInterceptor.clearAll();
            }
            FoliaSchedulerUtil.cancelAllTasks(this);
            if (databaseManager != null) {
                databaseManager.close();
                databaseManager = null;
            }
            for (DatabaseManager pending : new ArrayList<>(pendingClosingDatabases)) {
                pendingClosingDatabases.remove(pending);
                pending.close();
            }
            if (metrics != null) {
                try {
                    metrics.shutdown();
                } catch (Exception ignored) { }
            }
            if (packetEventsInitialized) {
                packetEventsInitialized = false;
                try {
                    var eventManager = PacketEvents.getAPI().getEventManager();
                    for (PacketListenerCommon listener : packetListeners) {
                        if (listener != null) eventManager.unregisterListener(listener);
                    }
                    packetListeners.clear();
                } catch (Exception ignored) { }
                try {
                    PacketEvents.getAPI().terminate();
                } catch (Exception ignored) { }
            }
        }
        getLogger().info("Disabled.");
    }

    public boolean reload() {
        synchronized (reloadLock) {
            if (disabling) return false;
            File configFile = new File(getDataFolder(), "config.yml");
            if (configFile.isFile()) {
                try {
                    YamlConfiguration probe = new YamlConfiguration();
                    probe.load(configFile);
                } catch (Exception e) {
                    getLogger().warning("Refusing to reload malformed config.yml ("
                            + e.getMessage() + ") — keeping active configuration.");
                    return false;
                }
            }
            if (seedIntegrityTask != null) seedIntegrityTask.stop();
            unregisterListeners();

            try (InputStream defaults = getResource("config.yml")) {
                ConfigMigrator.migrateIfNeeded(configFile, defaults, getLogger());
            } catch (Exception e) {
                getLogger().warning("Config migration during reload skipped: " + e.getMessage());
            }
            reloadConfig();
            pluginConfig = new PluginConfig(getConfig());

            DatabaseManager oldDb = null;
            if (pluginConfig.isDatabaseEnabled()) {
                if (databaseManager == null) {
                    initDatabaseIfEnabled();
                } else {
                    DatabaseManager currentDb = databaseManager;
                    int maxDays = pluginConfig.getDatabaseMaxEventAgeDays();
                    FoliaSchedulerUtil.runAsync(this, () -> currentDb.pruneOldEvents(maxDays));
                }
            } else if (databaseManager != null) {
                oldDb = databaseManager;
                databaseManager = null;
            }
            if (oldDb != null) {
                final DatabaseManager toClose = oldDb;
                pendingClosingDatabases.add(toClose);
                FoliaSchedulerUtil.runAsync(this, () -> {
                    try {
                        toClose.close();
                    } finally {
                        pendingClosingDatabases.remove(toClose);
                    }
                });
            }

            if (!pluginConfig.isEnchantmentRngEnabled() && enchantmentPacketInterceptor != null) {
                enchantmentPacketInterceptor.clearAll();
            }
            if (!pluginConfig.isSpoofGlobalSounds() && !pluginConfig.isSpoofDistantThunder()
                    && globalSoundCoordInterceptor != null) {
                globalSoundCoordInterceptor.clearAll();
            }
            if (!pluginConfig.isAntiEspEnabled() && antiEspInterceptor != null) {
                antiEspInterceptor.clearAll();
            }
            if (!pluginConfig.isTreasureMapProtectionEnabled() && mapSeedInterceptor != null) {
                mapSeedInterceptor.clearTrackedMapIds();
            }

            initUpdateCheckerIfEnabled();
            registerListeners();

            if (seedIntegrityTask != null) seedIntegrityTask.start();

            initOnlinePlayersRegionSafe();
            if (pluginConfig.isConfigAuditorEnabled()) {
                File root = resolveServerRoot();
                String mcVer = PlatformUtil.getMinecraftVersion();
                FoliaSchedulerUtil.runAsync(this, () -> setLastAuditReport(WorldConfigAuditor.auditServerRoot(root, mcVer)));
            }

            getLogger().info("Reloaded.");
            return true;
        }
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

    public void setLastAuditReport(WorldConfigAuditor.AuditReport report) {
        this.lastAuditReport = report;
        this.lastAuditGrade = report != null ? report.grade() : "UNAUDITED";
    }

    public WorldConfigAuditor.AuditReport getLastAuditReport()              { return lastAuditReport; }
    public McVersionUtil.ServerEraProfile getEraProfile()                   { return eraProfile; }
    public boolean                        isPacketEventsInitialized()       { return packetEventsInitialized; }
    public DiagnosticReportGenerator      getDiagnosticReportGenerator()    { return diagnosticReportGenerator; }
    @Override
    public CoreConfig                     getCoreConfig()                   { return pluginConfig; }
    public PluginConfig                   getPluginConfig()                 { return pluginConfig; }
    public SeedManager                    getSeedManager()                  { return seedManager; }
    public SeedIntegrityMonitor           getSeedIntegrityMonitor()         { return seedIntegrityMonitor; }
    public StructureReconMonitor          getStructureReconMonitor()        { return structureReconMonitor; }
    public CommandProtectionListener      getCommandProtectionListener()    { return commandProtectionListener; }
    public EnchantmentRngProtector        getEnchantmentRngProtector()      { return enchantmentRngProtector; }
    public LootTableRngProtector          getLootTableRngProtector()        { return lootTableRngProtector; }
    public EnchantmentPacketInterceptor   getEnchantmentPacketInterceptor() { return enchantmentPacketInterceptor; }
    public GlobalSoundCoordInterceptor    getGlobalSoundCoordInterceptor()  { return globalSoundCoordInterceptor; }
    public MapSeedInterceptor             getMapSeedInterceptor()           { return mapSeedInterceptor; }
    public AntiEspInterceptor             getAntiEspInterceptor()           { return antiEspInterceptor; }
    public EndSpikeProtector              getEndSpikeProtector()            { return endSpikeProtector; }
    public DatabaseManager                getDatabaseManager()              { return databaseManager; }
    public UpdateChecker                  getUpdateChecker()                { return updateChecker; }
    public AntiSeedCrackerAPI             getApi()                          { return apiService; }
}
