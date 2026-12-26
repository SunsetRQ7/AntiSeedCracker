package me.sunsetrqsv.antiseedcracker.util;

import java.util.Locale;

/**
 * Shared command normalization and quote/bracket-aware {@code /execute ... run ...}
 * chain unwrapping.
 */
public final class CommandUtil {

    static final int MAX_EXECUTE_DEPTH = 16;

    /**
     * Sentinel returned when an {@code /execute} chain exceeds {@link #MAX_EXECUTE_DEPTH}.
     * Callers must treat this fail-closed (block) so deep nesting cannot bypass command checks.
     */
    public static final String DEPTH_EXCEEDED_SENTINEL = "\0DEPTH_EXCEEDED";

    private CommandUtil() {}

    public static String normalizeRoot(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        while (s.startsWith("/")) {
            s = s.substring(1).trim();
        }
        int firstSpace = indexOfWhitespace(s);
        int colon = s.indexOf(':');
        if (colon >= 0 && (firstSpace < 0 || colon < firstSpace)) {
            s = s.substring(colon + 1);
        }
        return s.trim().toLowerCase(Locale.ROOT);
    }

    public static boolean startsWithWord(String normalized, String word) {
        if (normalized == null || !normalized.startsWith(word)) return false;
        return normalized.length() == word.length()
                || Character.isWhitespace(normalized.charAt(word.length()));
    }

    /**
     * Unwraps nested {@code execute ... run <cmd>} chains.
     *
     * @return the normalized final target command, {@link #DEPTH_EXCEEDED_SENTINEL} if nesting
     *         exceeds {@link #MAX_EXECUTE_DEPTH} (fail-closed), or {@code null} if not an
     *         execute chain with a {@code run} clause.
     */
    public static String resolveExecuteTarget(String normalized) {
        String current = normalized;
        for (int depth = 0; depth < MAX_EXECUTE_DEPTH; depth++) {
            if (!startsWithWord(current, "execute")) {
                return depth == 0 ? null : current;
            }
            int runIdx = findTopLevelRun(current);
            if (runIdx < 0) {
                return depth == 0 ? null : current;
            }
            current = normalizeRoot(current.substring(runIdx + 3));
        }
        if (startsWithWord(current, "execute")) {
            return DEPTH_EXCEEDED_SENTINEL;
        }
        return current;
    }

    /**
     * Finds the first top-level standalone {@code run} token, respecting both bracket/brace
     * nesting ({@code [...]}, {@code {...}}) and quoted strings ({@code "..."}, {@code '...'})
     * with backslash escapes so inputs like {@code @s[name="["] run seed} cannot desync depth.
     */
    static int findTopLevelRun(String s) {
        int bracketDepth = 0;
        char activeQuote = 0;
        boolean escaped = false;
        int n = s.length();

        for (int i = 0; i < n; i++) {
            char c = s.charAt(i);
            if (activeQuote != 0) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == activeQuote) {
                    activeQuote = 0;
                }
                continue;
            }
            if (c == '"' || c == '\'') {
                activeQuote = c;
            } else if (c == '[' || c == '{') {
                bracketDepth++;
            } else if (c == ']' || c == '}') {
                if (bracketDepth > 0) bracketDepth--;
            } else if (bracketDepth == 0 && c == 'r' && s.regionMatches(i, "run", 0, 3)) {
                boolean leftBoundary  = (i == 0) || Character.isWhitespace(s.charAt(i - 1));
                boolean rightBoundary = (i + 3 == n) || Character.isWhitespace(s.charAt(i + 3));
                if (leftBoundary && rightBoundary) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static int indexOfWhitespace(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (Character.isWhitespace(s.charAt(i))) return i;
        }
        return -1;
    }
}
