package me.sunsetrqsv.antiseedcracker.ui;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;

import java.util.Locale;

/**
 * Shared three-layer Kyori Adventure design system for AntiSeedCracker (Bukkit/Paper/Folia + Sponge).
 *
 * <p>Layer 1: Primitive palette tokens (WCAG AA >= 4.5:1 against dark Minecraft chat & console).
 * <p>Layer 2: Semantic tokens (BRAND, TEXT, MUTED, PASS, NATIVE, WARN, FAIL, OPT_IN, UNVERIFIED).
 * <p>Layer 3: Interactive component builders (compact headers, icon+text badges, toggle pills,
 * click-to-run / suggest / copy buttons, and pagers).
 */
public final class AscTheme {

    // ── Layer 1: Primitive Tokens ─────────────────────────────────────────────
    public static final int P_TEAL_300    = 0x5EEAD4;
    public static final int P_TEAL_400    = 0x2DD4BF;
    public static final int P_SLATE_100   = 0xF1F5F9;
    public static final int P_SLATE_400   = 0x94A3B8;
    public static final int P_SLATE_700   = 0x334155;
    public static final int P_EMERALD_400 = 0x4ADE80;
    public static final int P_SKY_400     = 0x38BDF8;
    public static final int P_AMBER_400   = 0xFBBF24;
    public static final int P_ROSE_400    = 0xF87171;
    public static final int P_PURPLE_400  = 0xC084FC;

    // ── Layer 2: Semantic Tokens ──────────────────────────────────────────────
    public static final TextColor BRAND      = TextColor.color(P_TEAL_300);
    public static final TextColor BRAND_DIM  = TextColor.color(P_TEAL_400);
    public static final TextColor TEXT       = TextColor.color(P_SLATE_100);
    public static final TextColor MUTED      = TextColor.color(P_SLATE_400);
    public static final TextColor DIVIDER    = TextColor.color(P_SLATE_700);
    public static final TextColor PASS       = TextColor.color(P_EMERALD_400);
    public static final TextColor NATIVE     = TextColor.color(P_SKY_400);
    public static final TextColor WARN       = TextColor.color(P_AMBER_400);
    public static final TextColor FAIL       = TextColor.color(P_ROSE_400);
    public static final TextColor OPT_IN     = TextColor.color(P_SLATE_400);
    public static final TextColor UNVERIFIED = TextColor.color(P_PURPLE_400);

    private AscTheme() {}

    /** Exports any {@link TextColor} as lowercase {@code #rrggbb} for CSS/HTML token sync. */
    public static String hex(TextColor color) {
        if (color == null) return "#94a3b8";
        return String.format(Locale.ROOT, "#%06x", color.value() & 0xFFFFFF);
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

    // ── Layer 3: Component Builders ───────────────────────────────────────────

    public static Component prefix() {
        return Component.text("ASC", BRAND, TextDecoration.BOLD)
                .append(Component.text(" | ", DIVIDER));
    }

    /**
     * Compact header that fits cleanly inside Minecraft's 320px default chat box without wrapping.
     */
    public static Component header(String title, String subtitle) {
        Component c = Component.empty()
                .append(Component.text("> ", DIVIDER))
                .append(Component.text("AntiSeedCracker", BRAND, TextDecoration.BOLD));
        if (title != null && !title.isEmpty()) {
            c = c.append(Component.text(" · ", DIVIDER))
                 .append(Component.text(title, TEXT, TextDecoration.BOLD));
        }
        if (subtitle != null && !subtitle.isEmpty()) {
            c = c.append(Component.text("  " + subtitle, MUTED));
        }
        return c;
    }

    public static Component boolBadge(boolean enabled) {
        return enabled
                ? Component.text("● ON", PASS, TextDecoration.BOLD)
                : Component.text("○ OFF", MUTED);
    }

    /**
     * Clickable status pill ([ON] / [OFF]) that runs a toggle command on click with a clear hover hint.
     */
    public static Component togglePill(boolean enabled, String toggleCommand, String hoverHint) {
        String label = enabled ? "[ON]" : "[OFF]";
        TextColor color = enabled ? PASS : MUTED;
        Component pill = Component.text(label, color, TextDecoration.BOLD);
        if (toggleCommand != null && !toggleCommand.isEmpty()) {
            pill = pill.clickEvent(ClickEvent.runCommand(toggleCommand));
        }
        if (hoverHint != null && !hoverHint.isEmpty()) {
            pill = pill.hoverEvent(HoverEvent.showText(Component.text(hoverHint, TEXT)));
        }
        return pill;
    }

    public static Component gradeBadge(String grade) {
        String g = (grade == null || grade.isBlank()) ? "UNAUDITED" : grade;
        return Component.text("[" + g + "]", gradeColor(g), TextDecoration.BOLD);
    }

    public static Component statusPill(String statusCode) {
        if (statusCode == null) {
            return Component.text("? UNVERIFIED", UNVERIFIED);
        }
        return switch (statusCode.toUpperCase(Locale.ROOT)) {
            case "PASS"        -> Component.text("● PASS", PASS, TextDecoration.BOLD);
            case "PASS_NATIVE", "NATIVE" -> Component.text("◆ NATIVE", NATIVE, TextDecoration.BOLD);
            case "WARNING", "WARN"       -> Component.text("▲ WARN", WARN, TextDecoration.BOLD);
            case "FAIL"        -> Component.text("✖ FAIL", FAIL, TextDecoration.BOLD);
            case "OPT_IN", "OPT-IN"      -> Component.text("○ OPT-IN", OPT_IN);
            default            -> Component.text("? UNVERIFIED", UNVERIFIED);
        };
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

    public static Component pagerBar(int page, int totalPages, String baseCommand) {
        int safeTotal = Math.max(1, totalPages);
        int safePage = Math.max(1, Math.min(page, safeTotal));
        Component bar = Component.text("  ");
        if (safePage > 1) {
            bar = bar.append(runButton("< Prev", baseCommand + " " + (safePage - 1),
                    "Go to page " + (safePage - 1), BRAND));
        } else {
            bar = bar.append(Component.text("[< Prev]", DIVIDER));
        }
        bar = bar.append(Component.text("  Page " + safePage + "/" + safeTotal + "  ", MUTED));
        if (safePage < safeTotal) {
            bar = bar.append(runButton("Next >", baseCommand + " " + (safePage + 1),
                    "Go to page " + (safePage + 1), BRAND));
        } else {
            bar = bar.append(Component.text("[Next >]", DIVIDER));
        }
        return bar;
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
}
