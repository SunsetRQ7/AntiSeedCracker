package me.sunsetrqsv.antiseedcracker.ui;

import me.sunsetrqsv.antiseedcracker.util.PlatformUtil;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier.Status;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;

/**
 * Centralized Adventure hex design system for AntiSeedCracker chat and console UI.
 *
 * <p>Delivers native Adventure components on Paper/Purpur/Folia/Leaf/Canvas (compatible with both
 * Adventure 4 and Adventure 5), Bungee JSON components with full hex/hover/click support on
 * Spigot players, and clean legacy section-colored text on CraftBukkit and consoles.
 */
public final class ChatTheme {

    public static final TextColor BRAND      = AscTheme.BRAND;
    public static final TextColor BRAND_DIM  = AscTheme.BRAND_DIM;
    public static final TextColor TEXT       = AscTheme.TEXT;
    public static final TextColor MUTED      = AscTheme.MUTED;
    public static final TextColor DIVIDER    = AscTheme.DIVIDER;
    public static final TextColor PASS       = AscTheme.PASS;
    public static final TextColor NATIVE     = AscTheme.NATIVE;
    public static final TextColor WARN       = AscTheme.WARN;
    public static final TextColor FAIL       = AscTheme.FAIL;
    public static final TextColor OPT_IN     = AscTheme.OPT_IN;
    public static final TextColor UNVERIFIED = AscTheme.UNVERIFIED;

    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();
    private static final LegacyComponentSerializer LEGACY_AMP = LegacyComponentSerializer.legacyAmpersand();
    private static final LegacyComponentSerializer LEGACY_SEC = LegacyComponentSerializer.legacySection();
    private static final GsonComponentSerializer GSON = GsonComponentSerializer.gson();

    // Cached reflection handles for native Paper Adventure (unrelocated) and Spigot Bungee chat.
    private static final Object NATIVE_GSON_INSTANCE;
    private static final Method NATIVE_GSON_DESERIALIZE;
    private static final Method NATIVE_SEND_MESSAGE;
    private static final Method BUNGEE_PARSE;
    private static final Method PLAYER_SPIGOT;
    private static final Method SPIGOT_SEND_MESSAGE;

    static {
        Object nativeGson = null;
        Method nativeDeser = null;
        Method nativeSend = null;
        if (PlatformUtil.HAS_NATIVE_ADVENTURE) {
            try {
                ClassLoader serverCl = CommandSender.class.getClassLoader();
                String compName = String.join(".", "net", "kyori", "adventure", "text", "Component");
                String gsonName = String.join(".", "net", "kyori", "adventure", "text", "serializer", "gson", "GsonComponentSerializer");
                Class<?> compCls = Class.forName(compName, false, serverCl);
                Class<?> gsonCls = Class.forName(gsonName, false, serverCl);
                nativeGson = gsonCls.getMethod("gson").invoke(null);
                nativeDeser = gsonCls.getMethod("deserialize", Object.class);
                nativeSend = CommandSender.class.getMethod("sendMessage", compCls);
            } catch (Throwable ignored) {
                nativeGson = null;
                nativeDeser = null;
                nativeSend = null;
            }
        }
        NATIVE_GSON_INSTANCE = nativeGson;
        NATIVE_GSON_DESERIALIZE = nativeDeser;
        NATIVE_SEND_MESSAGE = nativeSend;

        Method bungeeParse = null;
        Method playerSpigot = null;
        Method spigotSend = null;
        try {
            ClassLoader cl = Player.class.getClassLoader();
            Class<?> serializerCls = Class.forName("net.md_5.bungee.chat.ComponentSerializer", false, cl);
            Class<?> baseCompArrCls = Class.forName("[Lnet.md_5.bungee.api.chat.BaseComponent;", false, cl);
            bungeeParse = serializerCls.getMethod("parse", String.class);
            playerSpigot = Player.class.getMethod("spigot");
            Class<?> spigotInner = playerSpigot.getReturnType();
            spigotSend = spigotInner.getMethod("sendMessage", baseCompArrCls);
        } catch (Throwable ignored) {
            bungeeParse = null;
            playerSpigot = null;
            spigotSend = null;
        }
        BUNGEE_PARSE = bungeeParse;
        PLAYER_SPIGOT = playerSpigot;
        SPIGOT_SEND_MESSAGE = spigotSend;
    }

    private ChatTheme() {}

    /**
     * Cross-platform component delivery across Paper/Folia/Purpur/Leaf/Canvas, Spigot, and CraftBukkit.
     */
    public static void send(CommandSender sender, Component component) {
        if (sender == null || component == null) return;

        // 1. Paper/Purpur/Folia/Leaf/Canvas native Adventure (both Adventure 4 & 5)
        if (NATIVE_GSON_INSTANCE != null && NATIVE_GSON_DESERIALIZE != null && NATIVE_SEND_MESSAGE != null) {
            try {
                String json = GSON.serialize(component);
                Object nativeComp = NATIVE_GSON_DESERIALIZE.invoke(NATIVE_GSON_INSTANCE, json);
                NATIVE_SEND_MESSAGE.invoke(sender, nativeComp);
                return;
            } catch (Throwable ignored) { }
        }

        // 2. Spigot Player JSON delivery (full hex RGB, click/hover events, vanilla translatables)
        if (sender instanceof Player && BUNGEE_PARSE != null && PLAYER_SPIGOT != null && SPIGOT_SEND_MESSAGE != null) {
            try {
                String json = GSON.serialize(component);
                Object baseComponents = BUNGEE_PARSE.invoke(null, json);
                Object spigotView = PLAYER_SPIGOT.invoke(sender);
                if (spigotView != null && baseComponents != null) {
                    SPIGOT_SEND_MESSAGE.invoke(spigotView, baseComponents);
                    return;
                }
            } catch (Throwable ignored) { }
        }

        // 3. CraftBukkit / Spigot Console / Headless fallback
        sender.sendMessage(LEGACY_SEC.serialize(component));
    }

    public static boolean isPlayer(CommandSender sender) {
        return sender instanceof Player;
    }

    public static Component prefix() {
        return AscTheme.prefix();
    }

    public static Component header(CommandSender sender, String title, String subtitle) {
        return AscTheme.header(title, subtitle);
    }

    public static Component togglePill(boolean enabled, String toggleCommand, String hoverHint) {
        return AscTheme.togglePill(enabled, toggleCommand, hoverHint);
    }

    public static Component pagerBar(int page, int totalPages, String baseCommand) {
        return AscTheme.pagerBar(page, totalPages, baseCommand);
    }

    public static Component divider(CommandSender sender) {
        return Component.text(isPlayer(sender)
                ? "────────────────────────────────────────"
                : "────────────────────────────────────────────────────────", DIVIDER);
    }

    public static Component statusBadge(Status status) {
        if (status == null) {
            return Component.text("? UNVERIFIED", UNVERIFIED);
        }
        return switch (status) {
            case PASS        -> Component.text("● PASS", PASS, TextDecoration.BOLD);
            case PASS_NATIVE -> Component.text("◆ NATIVE", NATIVE, TextDecoration.BOLD);
            case WARNING     -> Component.text("▲ WARN", WARN, TextDecoration.BOLD);
            case FAIL        -> Component.text("✖ FAIL", FAIL, TextDecoration.BOLD);
            case OPT_IN      -> Component.text("○ OPT-IN", OPT_IN);
            case UNVERIFIED  -> Component.text("? UNVERIFIED", UNVERIFIED);
        };
    }

    public static Component boolBadge(boolean enabled) {
        return enabled
                ? Component.text("● ON", PASS, TextDecoration.BOLD)
                : Component.text("○ OFF", MUTED);
    }

    public static TextColor gradeColor(String grade) {
        if (grade == null) return MUTED;
        return switch (grade) {
            case "A+" -> PASS;
            case "A"  -> NATIVE;
            case "B"  -> WARN;
            case "C", "D" -> FAIL;
            default   -> MUTED;
        };
    }

    public static Component gradeBadge(String grade) {
        String g = (grade == null || grade.isBlank()) ? "UNAUDITED" : grade;
        return Component.text("[" + g + "]", gradeColor(g), TextDecoration.BOLD);
    }

    public static Component runButton(String label, String command, String hoverText, TextColor color) {
        return Component.text("[" + label + "]", color, TextDecoration.BOLD)
                .clickEvent(ClickEvent.runCommand(command))
                .hoverEvent(HoverEvent.showText(Component.text(hoverText, TEXT)));
    }

    public static Component suggestButton(String label, String command, String hoverText, TextColor color) {
        return Component.text("[" + label + "]", color, TextDecoration.BOLD)
                .clickEvent(ClickEvent.suggestCommand(command))
                .hoverEvent(HoverEvent.showText(Component.text(hoverText, TEXT)));
    }

    public static Component copyButton(String label, String copyPayload, String hoverText, TextColor color) {
        return Component.text("[" + label + "]", color, TextDecoration.BOLD)
                .clickEvent(ClickEvent.copyToClipboard(copyPayload))
                .hoverEvent(HoverEvent.showText(Component.text(hoverText, TEXT)));
    }

    public static Component urlLink(String label, String url) {
        return Component.text(label, NATIVE, TextDecoration.UNDERLINED)
                .clickEvent(ClickEvent.openUrl(url))
                .hoverEvent(HoverEvent.showText(Component.text("Open " + url, MUTED)));
    }

    public static Component errorWithHint(String message, String recoveryCommand) {
        Component c = Component.empty()
                .append(prefix())
                .append(Component.text("✖ ", FAIL, TextDecoration.BOLD))
                .append(Component.text(message, FAIL));
        if (recoveryCommand != null && !recoveryCommand.isEmpty()) {
            c = c.append(Component.text("  ", MUTED))
                 .append(suggestButton("Try " + recoveryCommand, recoveryCommand,
                         "Click to populate " + recoveryCommand, BRAND));
        }
        return c;
    }

    public static Component infoLine(String message) {
        return Component.empty()
                .append(prefix())
                .append(Component.text(message, TEXT));
    }

    public static Component successLine(String message) {
        return Component.empty()
                .append(prefix())
                .append(Component.text("● ", PASS, TextDecoration.BOLD))
                .append(Component.text(message, PASS));
    }

    public static Component warnLine(String message) {
        return Component.empty()
                .append(prefix())
                .append(Component.text("▲ ", WARN, TextDecoration.BOLD))
                .append(Component.text(message, WARN));
    }

    /**
     * Parses user-configured text supporting MiniMessage tags ({@code <red>}, {@code <#5EEAD4>}),
     * legacy {@code &} color codes, and {@code §} section codes without throwing.
     */
    public static Component parseUserText(String raw) {
        if (raw == null || raw.isEmpty()) return Component.empty();
        if (raw.indexOf('§') >= 0) {
            return LEGACY_SEC.deserialize(raw);
        }
        if (hasLegacyAmpersandCode(raw)) {
            return LEGACY_AMP.deserialize(raw);
        }
        if (raw.indexOf('<') >= 0 && raw.indexOf('>') > raw.indexOf('<')) {
            try {
                return MINI_MESSAGE.deserialize(raw);
            } catch (Exception ignored) {
                return LEGACY_AMP.deserialize(raw);
            }
        }
        return Component.text(raw, TEXT);
    }

    private static boolean hasLegacyAmpersandCode(String raw) {
        int len = raw.length();
        for (int i = 0; i < len - 1; i++) {
            if (raw.charAt(i) == '&') {
                char next = raw.charAt(i + 1);
                if ((next >= '0' && next <= '9')
                        || (next >= 'a' && next <= 'f')
                        || (next >= 'A' && next <= 'F')
                        || (next >= 'k' && next <= 'o')
                        || (next >= 'K' && next <= 'O')
                        || next == 'r' || next == 'R'
                        || next == 'x' || next == 'X'
                        || next == '#') {
                    return true;
                }
            }
        }
        return false;
    }
}
