package me.sunsetrqsv.antiseedcracker.util;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.Plugin;

public final class PlatformUtil {

    public static final boolean IS_CANVAS;
    public static final boolean IS_FOLIA;
    public static final boolean IS_LEAF;
    public static final boolean IS_PURPUR;
    public static final boolean IS_PAPER;
    public static final boolean IS_SPIGOT;
    public static final boolean HAS_NATIVE_ADVENTURE;

    static {
        IS_CANVAS = classExists("io.canvasmc.canvas.event.EntityTeleportAsyncEvent")
                 || classExists("io.canvasmc.canvas.simd.SIMDChecker");
        IS_FOLIA  = IS_CANVAS
                 || classExists("io.papermc.paper.threadedregions.RegionizedServer");
        IS_LEAF   = classExists("org.dreeam.leaf.config.ConfigModules")
                 || classExists("org.dreeam.leaf.config.EnumConfigCategory")
                 || classExists("org.dreeam.leaf.config.LeafWorldConfig");
        IS_PURPUR = IS_LEAF
                 || classExists("net.pl3x.purpur.PurpurConfig")
                 || classExists("org.purpurmc.purpur.PurpurConfig");
        IS_PAPER  = IS_FOLIA
                 || IS_PURPUR
                 || classExists("io.papermc.paper.ServerBuildInfo")
                 || classExists("io.papermc.paper.configuration.GlobalConfiguration")
                 || classExists("com.destroystokyo.paper.PaperConfig");
        IS_SPIGOT = IS_PAPER
                 || classExists("org.spigotmc.SpigotConfig");
        HAS_NATIVE_ADVENTURE = probeNativeAdventure();
    }

    private PlatformUtil() {}

    public static String name() {
        if (IS_CANVAS) return "Canvas (Folia)";
        if (IS_FOLIA)  return "Folia";
        if (IS_LEAF)   return "Leaf";
        if (IS_PURPUR) return "Purpur";
        if (IS_PAPER)  return "Paper";
        if (IS_SPIGOT) return "Spigot";
        return "CraftBukkit";
    }

    public static boolean classExists(String className) {
        try {
            Class.forName(className, false, PlatformUtil.class.getClassLoader());
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    @SuppressWarnings("deprecation")
    public static String getPluginVersion(Plugin plugin) {
        if (plugin == null) return "unknown";
        if (IS_PAPER) {
            String v = PaperCompatBridge.getPaperPluginVersion(plugin);
            if (v != null && !v.isBlank()) return v;
        }
        try {
            return plugin.getDescription().getVersion();
        } catch (Throwable ignored) {
            return "unknown";
        }
    }

    /**
     * Returns the running Minecraft version string safely across Paper, Folia, Spigot, and CraftBukkit
     * (never calling Paper-only {@code Bukkit.getMinecraftVersion()} unguarded).
     */
    public static String getMinecraftVersion() {
        if (IS_PAPER) {
            try {
                String v = Bukkit.getMinecraftVersion();
                if (v != null && !v.isBlank()) return v;
            } catch (Throwable ignored) { }
        }
        try {
            String bukkitVer = Bukkit.getBukkitVersion();
            if (bukkitVer != null && !bukkitVer.isBlank()) {
                int dash = bukkitVer.indexOf('-');
                return dash > 0 ? bukkitVer.substring(0, dash) : bukkitVer;
            }
        } catch (Throwable ignored) { }
        try {
            String ver = Bukkit.getVersion();
            if (ver != null && !ver.isBlank()) {
                McVersionUtil.ParsedVersion parsed = McVersionUtil.parse(ver);
                if (parsed.major() > 0) return parsed.toString();
                return ver;
            }
        } catch (Throwable ignored) { }
        return "unknown";
    }

    private static boolean probeNativeAdventure() {
        try {
            // Built dynamically so Shadow does not rewrite the runtime Paper class name.
            String compName = String.join(".", "net", "kyori", "adventure", "text", "Component");
            Class<?> nativeComp = Class.forName(compName, false, CommandSender.class.getClassLoader());
            CommandSender.class.getMethod("sendMessage", nativeComp);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
