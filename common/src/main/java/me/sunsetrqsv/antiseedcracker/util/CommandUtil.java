package me.sunsetrqsv.antiseedcracker.util;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Shared command normalization and Brigadier-grammar-aware {@code /execute ... run ...} and
 * {@code /return run ...} chain unwrapping.
 *
 * <p>Consumes Brigadier {@code /execute} subcommand arguments (including collapsed relative/local
 * coordinates such as {@code ~~~}, {@code ~1~2~3}, {@code ^^^}, and {@code ~~}) so literal
 * {@code run} tokens used as player names, scoreboard objectives, or NBT paths cannot hide a
 * trailing {@code run seed}, while legitimate commands like {@code /execute as @s run say run seed}
 * stop immediately at the true {@code run}.
 */
public final class CommandUtil {

    static final int MAX_EXECUTE_DEPTH = 16;

    /**
     * Sentinel returned when an {@code /execute} or {@code /return run} chain exceeds
     * {@link #MAX_EXECUTE_DEPTH}. Callers must treat this fail-closed (block) so deep
     * nesting cannot bypass command checks.
     */
    public static final String DEPTH_EXCEEDED_SENTINEL = "\0DEPTH_EXCEEDED";

    private record Token(String text, int start, int end) {}

    private CommandUtil() {}

    public static String normalizeRoot(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        int len = raw.length();
        int start = 0;
        int end = len;
        while (end > start && raw.charAt(end - 1) <= ' ') end--;
        while (start < end) {
            char c = raw.charAt(start);
            if (c <= ' ' || c == '/') start++;
            else break;
        }
        if (start >= end) return "";
        int firstSpace = -1;
        for (int i = start; i < end; i++) {
            if (Character.isWhitespace(raw.charAt(i))) {
                firstSpace = i;
                break;
            }
        }
        int searchEnd = (firstSpace < 0 ? end : firstSpace) - 1;
        int colon = -1;
        for (int i = searchEnd; i >= start; i--) {
            if (raw.charAt(i) == ':') {
                colon = i;
                break;
            }
        }
        if (colon >= 0) {
            start = colon + 1;
            while (start < end && raw.charAt(start) <= ' ') start++;
        }
        return raw.substring(start, end).toLowerCase(Locale.ROOT);
    }

    public static boolean isAdminCommandRoot(String raw) {
        String norm = normalizeRoot(raw);
        return startsWithWord(norm, "asc") || startsWithWord(norm, "antiseedcracker");
    }

    public static boolean startsWithWord(String normalized, String word) {
        if (normalized == null || !normalized.startsWith(word)) return false;
        return normalized.length() == word.length()
                || Character.isWhitespace(normalized.charAt(word.length()));
    }

    public static boolean isWrapperCommand(String normalized) {
        return startsWithWord(normalized, "execute") || startsWithWord(normalized, "return");
    }

    /**
     * Unwraps nested {@code execute ... run <cmd>} and {@code return run <cmd>} chains.
     *
     * @return the normalized final target command, {@link #DEPTH_EXCEEDED_SENTINEL} if nesting
     *         exceeds {@link #MAX_EXECUTE_DEPTH} (fail-closed), or {@code null} if not a
     *         wrapper chain with a {@code run} clause.
     */
    public static String resolveExecuteTarget(String normalized) {
        String current = normalized;
        for (int depth = 0; depth < MAX_EXECUTE_DEPTH; depth++) {
            if (!isWrapperCommand(current)) {
                return depth == 0 ? null : current;
            }
            int runIdx = findTopLevelRun(current);
            if (runIdx < 0) {
                return depth == 0 ? null : current;
            }
            current = normalizeRoot(current.substring(runIdx + 3));
        }
        if (isWrapperCommand(current)) {
            return DEPTH_EXCEEDED_SENTINEL;
        }
        return current;
    }

    /**
     * Finds the character offset of the true Brigadier {@code run} subcommand in a normalized
     * {@code execute ...} or {@code return ...} command, skipping {@code run} tokens that appear
     * as arguments to {@code as}, {@code if/unless}, {@code store}, etc., handling collapsed
     * coordinates ({@code ~~~}, {@code ~~}, {@code ^^^}), and respecting quoted strings
     * ({@code "..."}, {@code '...'}) and nested brackets/braces ({@code [...]}, {@code {...}}).
     */
    static int findTopLevelRun(String s) {
        List<Token> tokens = tokenizeTopLevel(s);
        if (tokens.size() < 2) return -1;

        String root = tokens.get(0).text();
        if (root.equals("return")) {
            return tokens.get(1).text().equals("run") ? tokens.get(1).start() : -1;
        }
        if (!root.equals("execute")) {
            for (Token t : tokens) {
                if (t.text().equals("run")) return t.start();
            }
            return -1;
        }

        int i = 1;
        int n = tokens.size();
        while (i < n) {
            String kw = tokens.get(i).text();
            switch (kw) {
                case "run" -> {
                    return tokens.get(i).start();
                }
                case "as", "at", "align", "anchored", "in", "on", "summon" -> i += 2;
                case "positioned" -> {
                    if (i + 1 < n && (tokens.get(i + 1).text().equals("as")
                            || tokens.get(i + 1).text().equals("over"))) {
                        i += 3;
                    } else {
                        i = advanceCoords(tokens, i + 1, 3);
                    }
                }
                case "rotated" -> {
                    if (i + 1 < n && tokens.get(i + 1).text().equals("as")) {
                        i += 3;
                    } else {
                        i = advanceCoords(tokens, i + 1, 2);
                    }
                }
                case "facing" -> {
                    if (i + 1 < n && tokens.get(i + 1).text().equals("entity")) {
                        i += 4;
                    } else {
                        i = advanceCoords(tokens, i + 1, 3);
                    }
                }
                case "store" -> i = advanceStore(tokens, i);
                case "if", "unless" -> i = advanceCondition(tokens, i);
                default -> i++;
            }
        }
        return -1;
    }

    private static int advanceStore(List<Token> tokens, int i) {
        int n = tokens.size();
        // store <result|success> <targetType> ...
        if (i + 2 >= n) return n;
        String targetType = tokens.get(i + 2).text();
        return switch (targetType) {
            case "score", "bossbar" -> i + 5;      // store result score <target> <objective>
            case "entity", "storage" -> i + 7;     // store result storage <src> <path> <type> <scale>
            case "block" -> advanceCoords(tokens, i + 3, 3) + 3; // <pos:3> <path> <type> <scale>
            default -> i + 3;
        };
    }

    private static int advanceCondition(List<Token> tokens, int i) {
        int n = tokens.size();
        // if|unless <condType> ...
        if (i + 1 >= n) return n;
        String cond = tokens.get(i + 1).text();
        return switch (cond) {
            case "dimension", "entity", "function", "predicate" -> i + 3;
            case "loaded" -> advanceCoords(tokens, i + 2, 3);
            case "biome", "block" -> advanceCoords(tokens, i + 2, 3) + 1;
            case "blocks" -> {
                int p1 = advanceCoords(tokens, i + 2, 3);
                int p2 = advanceCoords(tokens, p1, 3);
                int p3 = advanceCoords(tokens, p2, 3);
                yield p3 + 1; // <all|masked>
            }
            case "data" -> {
                if (i + 2 >= n) yield n;
                String kind = tokens.get(i + 2).text();
                yield kind.equals("block") ? advanceCoords(tokens, i + 3, 3) + 1 : i + 5;
            }
            case "items" -> {
                if (i + 2 >= n) yield n;
                String kind = tokens.get(i + 2).text();
                yield kind.equals("block") ? advanceCoords(tokens, i + 3, 3) + 2 : i + 6;
            }
            case "score" -> {
                // if score <target> <obj> matches <range>  (6 tokens from 'if')
                // if score <target> <obj> <op> <src> <srcObj> (7 tokens from 'if')
                if (i + 4 < n && tokens.get(i + 4).text().equals("matches")) {
                    yield i + 6;
                }
                yield i + 7;
            }
            default -> i + 2;
        };
    }

    /**
     * Consumes Brigadier coordinate tokens until {@code needed} components (2 for rotation,
     * 3 for Vec3/BlockPos) have been satisfied, accounting for spaceless relative/local
     * coordinates such as {@code ~~~}, {@code ~1~2~3}, {@code ^^^}, and {@code ~~}.
     */
    private static int advanceCoords(List<Token> tokens, int idx, int needed) {
        int consumed = 0;
        int n = tokens.size();
        while (idx < n && consumed < needed) {
            consumed += countCoordComponents(tokens.get(idx).text());
            idx++;
        }
        return idx;
    }

    static int countCoordComponents(String token) {
        if (token == null || token.isEmpty()) return 1;
        int markers = 0;
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            if (c == '~' || c == '^') {
                markers++;
            }
        }
        if (markers == 0) return 1;
        char first = token.charAt(0);
        // Handle hybrid forms like "10~20~30" (absolute first component + two relative markers).
        return (first == '~' || first == '^') ? markers : markers + 1;
    }

    /**
     * Splits a command into top-level whitespace-delimited tokens while keeping bracketed
     * selectors/NBT ({@code [...]}, {@code {...}}) and quoted strings ({@code "..."}, {@code '...'})
     * intact as single tokens.
     */
    private static List<Token> tokenizeTopLevel(String s) {
        List<Token> out = new ArrayList<>();
        int n = s.length();
        int bracketDepth = 0;
        char activeQuote = 0;
        boolean escaped = false;
        int tokenStart = -1;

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
            if (bracketDepth == 0 && Character.isWhitespace(c)) {
                if (tokenStart >= 0) {
                    out.add(new Token(s.substring(tokenStart, i), tokenStart, i));
                    tokenStart = -1;
                }
                continue;
            }
            if (tokenStart < 0) {
                tokenStart = i;
            }
            if ((c == '"' || c == '\'') && (tokenStart == i || bracketDepth > 0)) {
                activeQuote = c;
            } else if (c == '[' || c == '{') {
                bracketDepth++;
            } else if (c == ']' || c == '}') {
                if (bracketDepth > 0) bracketDepth--;
            }
        }
        if (tokenStart >= 0) {
            out.add(new Token(s.substring(tokenStart, n), tokenStart, n));
        }
        // Fail-safe: unclosed quotes or brackets (e.g. score holder "a[b") must not swallow trailing "run".
        if (activeQuote != 0 || bracketDepth > 0) {
            return tokenizeWhitespace(s);
        }
        return out;
    }

    private static List<Token> tokenizeWhitespace(String s) {
        List<Token> out = new ArrayList<>();
        int n = s.length();
        int tokenStart = -1;
        for (int i = 0; i < n; i++) {
            if (Character.isWhitespace(s.charAt(i))) {
                if (tokenStart >= 0) {
                    out.add(new Token(s.substring(tokenStart, i), tokenStart, i));
                    tokenStart = -1;
                }
            } else if (tokenStart < 0) {
                tokenStart = i;
            }
        }
        if (tokenStart >= 0) {
            out.add(new Token(s.substring(tokenStart, n), tokenStart, n));
        }
        return out;
    }

    public static int indexOfWhitespace(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (Character.isWhitespace(s.charAt(i))) return i;
        }
        return -1;
    }
}
