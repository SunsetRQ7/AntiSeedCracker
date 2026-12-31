package me.sunsetrqsv.antiseedcracker.util;

import java.util.Collection;
import java.util.Locale;
import java.util.UUID;

/**
 * Cross-version and cross-platform world matcher that supports legacy Bukkit names
 * ({@code world}, {@code world_nether}, {@code world_the_end}), MC 26.1+ canonical keys
 * ({@code minecraft:overworld}, {@code minecraft:the_nether}, {@code minecraft:the_end}),
 * custom namespaced dimensions ({@code myserver:arena}), UUIDs, and {@code "*"} wildcard.
 */
public final class WorldMatcher {

    private WorldMatcher() {}

    public static boolean matches(Collection<String> configuredWorlds,
                                  String worldName,
                                  String worldKey,
                                  UUID worldUid) {
        if (configuredWorlds == null || configuredWorlds.isEmpty()) {
            return false;
        }
        String normName = normalize(worldName);
        String normKey = normalize(worldKey);
        String keyPath = extractPath(normKey);
        String normUid = worldUid != null ? worldUid.toString().toLowerCase(Locale.ROOT) : "";

        for (String rawEntry : configuredWorlds) {
            String entry = normalize(rawEntry);
            if (entry.isEmpty()) continue;
            if (entry.equals("*")) return true;
            if (!normName.isEmpty() && entry.equals(normName)) return true;
            if (!normKey.isEmpty() && entry.equals(normKey)) return true;
            if (!keyPath.isEmpty() && entry.equals(keyPath)) return true;
            if (!normUid.isEmpty() && entry.equals(normUid)) return true;

            // Bridge legacy Bukkit default names <-> canonical minecraft:* keys seamlessly.
            if (isEquivalentVanillaAlias(entry, normName, normKey)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isEquivalentVanillaAlias(String entry, String normName, String normKey) {
        if ((entry.equals("minecraft:overworld") || entry.equals("overworld"))
                && (normName.equals("world") || normKey.equals("minecraft:overworld"))) {
            return true;
        }
        if ((entry.equals("world"))
                && normKey.equals("minecraft:overworld")) {
            return true;
        }
        if ((entry.equals("minecraft:the_nether") || entry.equals("the_nether"))
                && (normName.equals("world_nether") || normKey.equals("minecraft:the_nether"))) {
            return true;
        }
        if ((entry.equals("world_nether"))
                && normKey.equals("minecraft:the_nether")) {
            return true;
        }
        if ((entry.equals("minecraft:the_end") || entry.equals("the_end"))
                && (normName.equals("world_the_end") || normKey.equals("minecraft:the_end"))) {
            return true;
        }
        if ((entry.equals("world_the_end"))
                && normKey.equals("minecraft:the_end")) {
            return true;
        }
        return false;
    }

    private static String normalize(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
    }

    private static String extractPath(String namespacedKey) {
        if (namespacedKey.isEmpty()) return "";
        int colon = namespacedKey.indexOf(':');
        return colon >= 0 ? namespacedKey.substring(colon + 1) : namespacedKey;
    }
}
