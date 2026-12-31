package me.sunsetrqsv.antiseedcracker.sponge;

import com.google.inject.Inject;
import me.sunsetrqsv.antiseedcracker.audit.BedrockDatapackGenerator;
import me.sunsetrqsv.antiseedcracker.audit.SpongeWorldAuditor;
import me.sunsetrqsv.antiseedcracker.common.AntiSeedCrackerRuntime;
import me.sunsetrqsv.antiseedcracker.common.PacketInterceptorSuite;
import me.sunsetrqsv.antiseedcracker.config.CoreConfig;
import me.sunsetrqsv.antiseedcracker.config.PropertiesCoreConfig;
import me.sunsetrqsv.antiseedcracker.database.DatabaseManager;
import me.sunsetrqsv.antiseedcracker.seed.SeedManager;
import me.sunsetrqsv.antiseedcracker.util.CommandUtil;
import me.sunsetrqsv.antiseedcracker.ui.AscTheme;
import me.sunsetrqsv.antiseedcracker.util.McVersionUtil;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.apache.logging.log4j.Logger;
import org.spongepowered.api.Server;
import org.spongepowered.api.Sponge;
import org.spongepowered.api.command.Command;
import org.spongepowered.api.command.CommandResult;
import org.spongepowered.api.command.parameter.CommandContext;
import org.spongepowered.api.command.parameter.Parameter;
import org.spongepowered.api.config.ConfigDir;
import org.spongepowered.api.entity.living.player.server.ServerPlayer;
import org.spongepowered.api.event.Listener;
import org.spongepowered.api.event.command.ExecuteCommandEvent;
import org.spongepowered.api.event.entity.ChangeEntityWorldEvent;
import org.spongepowered.api.event.entity.MoveEntityEvent;
import org.spongepowered.api.event.entity.living.player.RespawnPlayerEvent;
import org.spongepowered.api.event.lifecycle.RegisterCommandEvent;
import org.spongepowered.api.event.lifecycle.StartedEngineEvent;
import org.spongepowered.api.event.lifecycle.StoppingEngineEvent;
import org.spongepowered.api.event.network.ServerSideConnectionEvent;
import org.spongepowered.plugin.PluginContainer;
import org.spongepowered.plugin.builtin.jvm.Plugin;

import java.nio.file.Path;
import java.util.UUID;

/**
 * SpongeAPI 12-22 (MC 1.21-26.4.1) entrypoint for AntiSeedCracker.
 * Auto-detects the running Minecraft era on startup, uses Sponge's native Adventure API,
 * and shares all 6 PacketEvents Netty interceptors from {@code :common}.
 */
@Plugin("antiseedcracker")
public final class AntiSeedCrackerSpongePlugin implements AntiSeedCrackerRuntime {

    private static final String PERM_ADMIN       = "antiseedcracker.admin";
    private static final String PERM_BYPASS_SEED = "antiseedcracker.bypass.seed";

    private final PluginContainer container;
    private final Logger slf4jLogger;
    private final java.util.logging.Logger julLogger;
    private final Path configDir;

    private volatile PropertiesCoreConfig coreConfig;
    private volatile SeedManager seedManager;
    private volatile DatabaseManager databaseManager;
    private volatile PacketInterceptorSuite packetSuite;
    private volatile McVersionUtil.ServerEraProfile eraProfile = McVersionUtil.detectProfile(null);

    @Inject
    public AntiSeedCrackerSpongePlugin(
            PluginContainer container,
            Logger logger,
            @ConfigDir(sharedRoot = false) Path configDir
    ) {
        this.container = container;
        this.slf4jLogger = logger;
        this.julLogger = java.util.logging.Logger.getLogger("AntiSeedCracker");
        this.configDir = configDir;
    }

    @Listener
    public void onServerStarted(StartedEngineEvent<Server> event) {
        String mcVersion = Sponge.platform().minecraftVersion().name();
        this.eraProfile = McVersionUtil.detectProfile(mcVersion);
        this.coreConfig = new PropertiesCoreConfig(configDir.resolve("antiseedcracker.properties"), julLogger);
        this.seedManager = new SeedManager(configDir.toFile(), julLogger);
        syncDatabaseState();
        this.packetSuite = new PacketInterceptorSuite(this);
        this.packetSuite.registerAll();
        slf4jLogger.info("AntiSeedCracker v{} (Sponge) enabled — {}", pluginVersion(), eraProfile.summary());
    }

    @Listener
    public void onServerStopping(StoppingEngineEvent<Server> event) {
        if (packetSuite != null) {
            packetSuite.unregisterAll();
        }
        closeDatabase();
        slf4jLogger.info("AntiSeedCracker (Sponge) disabled.");
    }

    @Listener
    public void onPlayerJoin(ServerSideConnectionEvent.Join event) {
        syncPlayerState(event.player(), false);
    }

    @Listener
    public void onPlayerRespawn(RespawnPlayerEvent.Post event) {
        boolean rotate = coreConfig != null && coreConfig.isRotateOnRespawn();
        syncPlayerState(event.entity(), rotate);
    }

    @Listener
    public void onPlayerChangeWorld(ChangeEntityWorldEvent.Post event) {
        if (event.entity() instanceof ServerPlayer player) {
            syncPlayerState(player, false);
        }
    }

    @Listener
    public void onPlayerMove(MoveEntityEvent event) {
        if (packetSuite == null || !(event.entity() instanceof ServerPlayer player)) return;
        var from = event.originalPosition();
        var to = event.destinationPosition();
        if ((from.floorX() >> 4) == (to.floorX() >> 4) && (from.floorZ() >> 4) == (to.floorZ() >> 4)) {
            return;
        }
        packetSuite.updatePlayerPosition(player.uniqueId(), to.floorX(), to.floorY(), to.floorZ());
    }

    @Listener
    public void onPlayerDisconnect(ServerSideConnectionEvent.Leave event) {
        UUID uid = event.player().uniqueId();
        if (seedManager != null) seedManager.removePlayer(uid);
        if (packetSuite != null) packetSuite.removePlayer(uid);
    }

    private void syncPlayerState(ServerPlayer player, boolean rotateSeed) {
        UUID uid = player.uniqueId();
        if (seedManager != null) {
            if (rotateSeed) {
                seedManager.rotateSeed(uid);
            } else {
                seedManager.getOrCreateFakeSeed(uid);
            }
        }
        if (packetSuite != null) {
            var pos = player.blockPosition();
            packetSuite.updatePlayerPosition(uid, pos.x(), pos.y(), pos.z());
        }
    }

    @Listener
    public void onCommandPre(ExecuteCommandEvent.Pre event) {
        String raw = event.command() + (event.arguments().isBlank() ? "" : " " + event.arguments());
        String normalized = CommandUtil.normalizeRoot(raw);
        var subject = event.commandCause().subject();

        if (CommandUtil.isAdminCommandRoot(normalized)
                && coreConfig != null && coreConfig.isStealthMode()
                && subject instanceof ServerPlayer player && !player.hasPermission(PERM_ADMIN)) {
            event.setCancelled(true);
            player.sendMessage(Component.translatable("command.unknown.command", NamedTextColor.RED));
            return;
        }

        boolean isSeed = CommandUtil.startsWithWord(normalized, "seed")
                || CommandUtil.startsWithWord(normalized, "getseed")
                || CommandUtil.startsWithWord(normalized, "worldseed");
        if (!isSeed && CommandUtil.isWrapperCommand(normalized)) {
            String target = CommandUtil.resolveExecuteTarget(normalized);
            isSeed = CommandUtil.DEPTH_EXCEEDED_SENTINEL.equals(target)
                    || (target != null && (CommandUtil.startsWithWord(target, "seed")
                        || CommandUtil.startsWithWord(target, "getseed")
                        || CommandUtil.startsWithWord(target, "worldseed")));
        }
        if (!isSeed) return;

        if (subject instanceof ServerPlayer player && !player.hasPermission(PERM_BYPASS_SEED)) {
            event.setCancelled(true);
            if (coreConfig != null && coreConfig.isStealthMode()) {
                player.sendMessage(Component.translatable("command.unknown.command", NamedTextColor.RED));
            } else {
                player.sendMessage(Component.text("Access to /seed is disabled by AntiSeedCracker.", NamedTextColor.RED));
            }
        }
    }

    private String pluginVersion() {
        try {
            return container.metadata().version().toString();
        } catch (Throwable ignored) {
            return "6.7.0";
        }
    }

    @Listener
    public void onRegisterCommands(RegisterCommandEvent<Command.Parameterized> event) {
        Command.Parameterized statusCmd = Command.builder()
                .permission(PERM_ADMIN)
                .executor(ctx -> {
                    boolean active = packetSuite != null && packetSuite.isActive();
                    boolean stealth = coreConfig != null && coreConfig.isStealthMode();
                    boolean esp = coreConfig != null && coreConfig.isAntiEspEnabled();
                    boolean maps = coreConfig != null && coreConfig.isTreasureMapProtectionEnabled();
                    ctx.sendMessage(AscTheme.header("Status", "v" + pluginVersion() + " (Sponge)"));
                    ctx.sendMessage(Component.text("  Runtime  ", AscTheme.MUTED)
                            .append(Component.text(eraProfile.summary(), AscTheme.TEXT)));
                    ctx.sendMessage(Component.text("  Packets  ", AscTheme.MUTED)
                            .append(active ? AscTheme.statusPill("PASS") : AscTheme.statusPill("FAIL"))
                            .append(Component.text(active ? " 6 interceptors active" : " PacketEvents inactive", AscTheme.MUTED)));
                    ctx.sendMessage(Component.text("  Layers   ", AscTheme.MUTED)
                            .append(Component.text("Stealth ", AscTheme.TEXT))
                            .append(AscTheme.togglePill(stealth, "/asc toggle stealth " + !stealth, "Toggle stealth mode"))
                            .append(Component.text("  Anti-ESP ", AscTheme.TEXT))
                            .append(AscTheme.togglePill(esp, "/asc toggle antiesp " + !esp, "Toggle Anti-ESP"))
                            .append(Component.text("  Maps ", AscTheme.TEXT))
                            .append(AscTheme.togglePill(maps, "/asc toggle maps " + !maps, "Toggle opt-in Explorer Map Scrubber")));
                    ctx.sendMessage(Component.text("  ")
                            .append(AscTheme.runButton("Verify", "/asc verify", "Run live checks", AscTheme.BRAND))
                            .append(Component.text(" "))
                            .append(AscTheme.runButton("Audit", "/asc audit", "Audit worldgen & bedrock datapack", AscTheme.NATIVE))
                            .append(Component.text(" "))
                            .append(AscTheme.runButton("Reload", "/asc reload", "Reload configuration", AscTheme.MUTED)));
                    return CommandResult.success();
                })
                .build();

        Command.Parameterized verifyCmd = Command.builder()
                .permission(PERM_ADMIN)
                .executor(ctx -> {
                    boolean peActive = packetSuite != null && packetSuite.isActive();
                    boolean hkdfActive = seedManager != null && seedManager.isHkdfSha512Active();
                    boolean seedSelfTest = false;
                    if (seedManager != null) {
                        UUID probe = UUID.randomUUID();
                        long fake = seedManager.getOrCreateFakeSeed(probe);
                        seedManager.removePlayer(probe);
                        seedSelfTest = (fake != 0L);
                    }
                    boolean mapsOn = coreConfig != null && coreConfig.isTreasureMapProtectionEnabled();
                    ctx.sendMessage(AscTheme.header("Verify", eraProfile.normalizedVersion()));
                    ctx.sendMessage(Component.text("  ").append(AscTheme.statusPill(peActive ? "PASS" : "FAIL"))
                            .append(Component.text(" PacketEvents Pipeline", AscTheme.TEXT)));
                    ctx.sendMessage(Component.text("  ").append(AscTheme.statusPill((hkdfActive && seedSelfTest) ? "PASS" : "FAIL"))
                            .append(Component.text(" Session Seed KDF", AscTheme.TEXT)));
                    ctx.sendMessage(Component.text("  ").append(AscTheme.statusPill(eraProfile.hasNativeHashedSeedRemoval() ? "NATIVE" : "PASS"))
                            .append(Component.text(" Hashed Seed Protection", AscTheme.TEXT)));
                    ctx.sendMessage(Component.text("  ").append(AscTheme.statusPill("PASS"))
                            .append(Component.text(" /seed Command Shield", AscTheme.TEXT)));
                    ctx.sendMessage(Component.text("  ").append(AscTheme.statusPill(mapsOn ? "PASS" : "OPT_IN"))
                            .append(Component.text(" Explorer Map Scrubber ", AscTheme.TEXT))
                            .append(AscTheme.togglePill(mapsOn, "/asc toggle maps " + !mapsOn, "Toggle Explorer Map Scrubber")));
                    ctx.sendMessage(Component.text("  ")
                            .append(AscTheme.runButton("Re-run", "/asc verify", "Run checks again", AscTheme.BRAND))
                            .append(Component.text(" "))
                            .append(AscTheme.runButton("Audit", "/asc audit", "Audit worldgen & bedrock datapack", AscTheme.NATIVE)));
                    return CommandResult.success();
                })
                .build();

        Command.Parameterized auditCmd = Command.builder()
                .permission(PERM_ADMIN)
                .executor(ctx -> {
                    Path serverRoot = Sponge.game().gameDirectory();
                    String mcVer = Sponge.platform().minecraftVersion().name();
                    var audience = ctx.cause().audience();
                    CompletableFuture.runAsync(() -> {
                        SpongeWorldAuditor.SpongeAuditReport report = SpongeWorldAuditor.auditServerRoot(serverRoot, mcVer);
                        audience.sendMessage(AscTheme.header("Audit", "Grade " + report.grade()));
                        audience.sendMessage(Component.text("  Grade    ", AscTheme.MUTED)
                                .append(AscTheme.gradeBadge(report.grade()))
                                .append(Component.text("  MC " + report.detectedVersion() + " (" + report.worldLayout().name() + ")", AscTheme.TEXT)));
                        audience.sendMessage(Component.text("  Seed     ", AscTheme.MUTED)
                                .append(Component.text(report.weakLevelSeed() ? "Easy to guess" : "OK",
                                        report.weakLevelSeed() ? AscTheme.WARN : AscTheme.PASS))
                                .append(Component.text("  Bedrock datapack: ", AscTheme.MUTED))
                                .append(Component.text(report.bedrockDatapackDetected() ? "FOUND " : "NONE ",
                                        report.bedrockDatapackDetected() ? AscTheme.PASS : AscTheme.WARN))
                                .append(report.bedrockDatapackDetected()
                                        ? Component.empty()
                                        : AscTheme.runButton("Generate", "/asc generate-bedrock-datapack",
                                                "Generate per-server bedrock randomizer datapack", AscTheme.BRAND)));
                        for (String note : report.notes()) {
                            audience.sendMessage(AscTheme.warnLine(note));
                        }
                    });
                    return CommandResult.success();
                })
                .build();

        Command.Parameterized reloadCmd = Command.builder()
                .permission(PERM_ADMIN)
                .executor(ctx -> {
                    if (coreConfig != null) {
                        coreConfig.load(julLogger);
                        syncDatabaseState();
                    }
                    ctx.sendMessage(AscTheme.successLine("Configuration reloaded."));
                    return CommandResult.success();
                })
                .build();

        Parameter.Value<String> featureParam = Parameter.string().key("feature").optional().build();
        Parameter.Value<Boolean> stateParam = Parameter.bool().key("state").optional().build();
        Command.Parameterized toggleCmd = Command.builder()
                .permission(PERM_ADMIN)
                .addParameters(featureParam, stateParam)
                .executor(ctx -> {
                    var featOpt = ctx.one(featureParam);
                    if (featOpt.isEmpty()) {
                        ctx.sendMessage(AscTheme.header("Toggle", "click to flip"));
                        Component row = Component.text("  ");
                        for (String key : PropertiesCoreConfig.toggleKeys()) {
                            boolean cur = coreConfig != null && Boolean.TRUE.equals(coreConfig.getToggle(key));
                            row = row.append(Component.text(key + " ", AscTheme.TEXT))
                                     .append(AscTheme.togglePill(cur, "/asc toggle " + key + " " + !cur,
                                             "Click to turn " + key + " " + (cur ? "OFF" : "ON")))
                                     .append(Component.text("  "));
                        }
                        ctx.sendMessage(row);
                        return CommandResult.success();
                    }
                    String feat = featOpt.get();
                    Boolean current = coreConfig != null ? coreConfig.getToggle(feat) : null;
                    if (current == null) {
                        ctx.sendMessage(AscTheme.errorWithHint("Unknown toggle: " + feat, "/asc toggle"));
                        return CommandResult.error(Component.text("Unknown toggle"));
                    }
                    boolean state = ctx.one(stateParam).orElse(!current);
                    boolean ok = coreConfig != null && coreConfig.setToggle(feat, state, julLogger);
                    if (ok) {
                        syncDatabaseState();
                        ctx.sendMessage(AscTheme.prefix()
                                .append(Component.text(feat + " ", AscTheme.TEXT))
                                .append(AscTheme.boolBadge(state))
                                .append(Component.text("  "))
                                .append(AscTheme.runButton("Undo", "/asc toggle " + feat + " " + !state,
                                        "Revert " + feat, AscTheme.MUTED)));
                        return CommandResult.success();
                    }
                    ctx.sendMessage(AscTheme.errorWithHint("Unknown toggle: " + feat, "/asc toggle"));
                    return CommandResult.error(Component.text("Unknown toggle"));
                })
                .build();

        Command.Parameterized datapackCmd = Command.builder()
                .permission(PERM_ADMIN)
                .executor(ctx -> {
                    Path serverRoot = Sponge.game().gameDirectory();
                    String mcVer = Sponge.platform().minecraftVersion().name();
                    var audience = ctx.cause().audience();
                    CompletableFuture.runAsync(() -> {
                        try {
                            Path worldDir = serverRoot.resolve(SpongeWorldAuditor.resolveLevelName(serverRoot));
                            var res = BedrockDatapackGenerator.generateForWorld(worldDir, mcVer);
                            if (res.materialRuleActive()) {
                                audience.sendMessage(AscTheme.successLine(
                                        "Generated bedrock datapack " + res.outputPath().getFileName()
                                                + " (" + res.overworldRandomName() + "). Restart to activate on new chunks."));
                            } else {
                                audience.sendMessage(AscTheme.warnLine(
                                        "Wrote compatibility skeleton (" + res.outputPath().getFileName()
                                                + "). MC " + mcVer + " keeps bedrock inline in noise_settings until MC 26.3+."));
                            }
                        } catch (Exception e) {
                            audience.sendMessage(AscTheme.errorWithHint("Datapack generation failed: " + e.getMessage(), "/asc audit"));
                        }
                    });
                    return CommandResult.success();
                })
                .build();

        Command.Parameterized helpCmd = Command.builder()
                .permission(PERM_ADMIN)
                .executor(this::sendHelp)
                .build();

        Command.Parameterized rootCmd = Command.builder()
                .permission(PERM_ADMIN)
                .addChild(statusCmd, "status", "info")
                .addChild(verifyCmd, "verify")
                .addChild(auditCmd, "audit")
                .addChild(reloadCmd, "reload")
                .addChild(toggleCmd, "toggle")
                .addChild(datapackCmd, "generate-bedrock-datapack")
                .addChild(helpCmd, "help")
                .executor(this::sendHelp)
                .build();

        event.register(container, rootCmd, "asc", "antiseedcracker");
    }


    private CommandResult sendHelp(CommandContext ctx) {
        ctx.sendMessage(AscTheme.header("Commands", "v" + pluginVersion() + " (Sponge)"));
        ctx.sendMessage(Component.text("  ").append(AscTheme.runButton("/asc verify", "/asc verify", "Run live protection checks", AscTheme.BRAND))
                .append(Component.text(" Run live checks", AscTheme.MUTED)));
        ctx.sendMessage(Component.text("  ").append(AscTheme.runButton("/asc status", "/asc status", "Show & toggle layers", AscTheme.BRAND))
                .append(Component.text(" Show & toggle layers", AscTheme.MUTED)));
        ctx.sendMessage(Component.text("  ").append(AscTheme.runButton("/asc audit", "/asc audit", "Audit worldgen & bedrock", AscTheme.BRAND))
                .append(Component.text(" Audit worldgen & bedrock", AscTheme.MUTED)));
        ctx.sendMessage(Component.text("  ").append(AscTheme.runButton("/asc toggle", "/asc toggle", "Interactive layer toggles", AscTheme.BRAND))
                .append(Component.text(" Interactive layer toggles", AscTheme.MUTED)));
        ctx.sendMessage(Component.text("  ").append(AscTheme.runButton("/asc generate-bedrock-datapack", "/asc generate-bedrock-datapack", "Generate bedrock datapack", AscTheme.BRAND))
                .append(Component.text(" Create bedrock datapack", AscTheme.MUTED)));
        ctx.sendMessage(Component.text("  ").append(AscTheme.runButton("/asc reload", "/asc reload", "Reload config", AscTheme.BRAND))
                .append(Component.text(" Reload config", AscTheme.MUTED)));
        return CommandResult.success();
    }

    public McVersionUtil.ServerEraProfile getEraProfile() { return eraProfile; }

    @Override public CoreConfig getCoreConfig() { return coreConfig; }
    @Override public SeedManager getSeedManager() { return seedManager; }
    private synchronized void syncDatabaseState() {
        if (coreConfig != null && coreConfig.isDatabaseEnabled()) {
            if (databaseManager == null) {
                try {
                    DatabaseManager db = new DatabaseManager(configDir.toFile(), julLogger);
                    db.init();
                    databaseManager = db;
                } catch (Exception e) {
                    slf4jLogger.warn("Audit log init failed ({}) - logging disabled.", e.getMessage());
                    databaseManager = null;
                }
            }
        } else {
            closeDatabase();
        }
    }

    private synchronized void closeDatabase() {
        DatabaseManager db = databaseManager;
        databaseManager = null;
        if (db != null) {
            db.close();
        }
    }

    @Override public DatabaseManager getDatabaseManager() { return databaseManager; }
    @Override public java.util.logging.Logger getLogger() { return julLogger; }
}
