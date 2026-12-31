package me.sunsetrqsv.antiseedcracker;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Bytecode-level integration tests run by Gradle {@code integrationTest} against the shaded JAR.
 * Uses ASM {@link ClassReader} (Java 21 compatible) to verify:
 * 1. Every non-multi-release class file in the shaded JAR has classfile major version {@code <= 65} (Java 21).
 * 2. Every relocated class reference under {@code me/sunsetrqsv/antiseedcracker/lib/} exists in the shaded JAR.
 * 3. Zero unshaded PacketEvents, bStats, or Adventure classes leaked.
 * 4. Spigot/CraftBukkit isolation: no core plugin class outside explicitly guarded Paper bridge classes
 *    references {@code io/papermc/} or {@code com/destroystokyo/} bytecode types.
 * 5. {@code plugin.yml} declares {@code api-version: '1.21'}.
 */
final class ShadedJarIntegrityIT {

    private static final String SHADED_LIB_PREFIX = "me/sunsetrqsv/antiseedcracker/lib/";
    private static final int    JAVA_21_MAJOR     = 65;

    private static final Set<String> ALLOWED_PAPER_BRIDGE_CLASSES = Set.of(
            "me/sunsetrqsv/antiseedcracker/util/PaperCompatBridge",
            "me/sunsetrqsv/antiseedcracker/util/PaperCompatBridge$PaperRegistryOps",
            "me/sunsetrqsv/antiseedcracker/util/PaperCompatBridge$PaperDataComponentOps",
            "me/sunsetrqsv/antiseedcracker/scheduler/FoliaSchedulerUtil$PaperSchedulerOps",
            "me/sunsetrqsv/antiseedcracker/listeners/CommandProtectionListener$PaperAsyncTabBridge",
            "me/sunsetrqsv/antiseedcracker/listeners/SlimeChunkObfuscator$PaperPreSpawnBridge",
            "me/sunsetrqsv/antiseedcracker/listeners/EnchantmentRngProtector$PaperPostRespawnBridge",
            "me/sunsetrqsv/antiseedcracker/listeners/PlayerSessionListener$PaperPostRespawnBridge"
    );

    @Test
    void shadedJarHasJava21BytecodeZeroMissingRefsZeroLeaksAndSpigotIsolation() throws IOException {
        String jarPathProp = System.getProperty("shaded.jar");
        assertTrue(jarPathProp != null && !jarPathProp.isBlank(),
                "System property 'shaded.jar' must be configured in Gradle integrationTest.");
        Path jarPath = Path.of(jarPathProp);
        assertTrue(Files.isRegularFile(jarPath), "Shaded JAR not found: " + jarPath);

        Set<String> presentClasses = new HashSet<>();
        List<String> unshadedLeaks = new ArrayList<>();

        try (JarFile jar = new JarFile(jarPath.toFile())) {
            JarEntry pluginYmlEntry = jar.getJarEntry("plugin.yml");
            assertNotNull(pluginYmlEntry, "plugin.yml missing from shaded JAR.");
            try (InputStream in = jar.getInputStream(pluginYmlEntry)) {
                String pluginYml = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                assertTrue(pluginYml.contains("api-version: '1.21'"),
                        "plugin.yml must declare api-version: '1.21' for 1.21-26.4.1 support.");
            }

            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String name = entry.getName();
                if (!entry.isDirectory() && name.endsWith(".class")) {
                    String internalName = name.substring(0, name.length() - ".class".length());
                    presentClasses.add(internalName);
                    if (internalName.startsWith("com/github/retrooper/packetevents/")
                            || internalName.startsWith("io/github/retrooper/packetevents/")
                            || internalName.startsWith("org/bstats/")
                            || internalName.startsWith("net/kyori/adventure/")
                            || internalName.startsWith("net/kyori/option/")) {
                        unshadedLeaks.add(internalName);
                    }
                }
            }

            assertTrue(unshadedLeaks.isEmpty(),
                    "Unshaded classes leaked into final JAR: " + unshadedLeaks);
            assertTrue(presentClasses.contains("me/sunsetrqsv/antiseedcracker/AntiSeedCrackerPlugin"),
                    "Main plugin class missing from shaded JAR.");

            List<String> missingRefs = new ArrayList<>();
            List<String> paperLeaksOnSpigot = new ArrayList<>();
            List<String> tooNewBytecode = new ArrayList<>();

            entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String name = entry.getName();
                if (entry.isDirectory() || !name.endsWith(".class") || name.startsWith("META-INF/versions/")) {
                    continue;
                }
                String ownerInternal = name.substring(0, name.length() - ".class".length());
                boolean isOwnPluginClass = ownerInternal.startsWith("me/sunsetrqsv/antiseedcracker/")
                        && !ownerInternal.startsWith(SHADED_LIB_PREFIX);

                byte[] bytes;
                try (InputStream in = jar.getInputStream(entry)) {
                    bytes = in.readAllBytes();
                }

                // Classfile bytes 6..7 store the big-endian major version (65 = Java 21, 69 = Java 25).
                if (bytes.length >= 8) {
                    int major = ((bytes[6] & 0xFF) << 8) | (bytes[7] & 0xFF);
                    if (major > JAVA_21_MAJOR) {
                        tooNewBytecode.add(name + " (major=" + major + ")");
                    }
                }

                ClassReader reader = new ClassReader(bytes);
                char[] buf = new char[reader.getMaxStringLength()];
                int itemCount = reader.getItemCount();
                for (int idx = 1; idx < itemCount; idx++) {
                    int offset = reader.getItem(idx);
                    if (offset > 0 && bytes[offset - 1] == 7) { // CONSTANT_Class_info tag == 7
                        String ref = reader.readUTF8(offset, buf);
                        if (ref == null) continue;
                        if (ref.startsWith("[")) {
                            int lIdx = ref.indexOf('L');
                            if (lIdx >= 0 && ref.endsWith(";")) {
                                ref = ref.substring(lIdx + 1, ref.length() - 1);
                            } else {
                                continue;
                            }
                        }
                        if (ref.startsWith(SHADED_LIB_PREFIX) && !presentClasses.contains(ref)) {
                            missingRefs.add(name + " -> " + ref);
                        }
                        if (isOwnPluginClass
                                && !ALLOWED_PAPER_BRIDGE_CLASSES.contains(ownerInternal)
                                && (ref.startsWith("io/papermc/") || ref.startsWith("com/destroystokyo/"))) {
                            paperLeaksOnSpigot.add(ownerInternal + " -> " + ref);
                        }
                    }
                }
            }

            assertTrue(tooNewBytecode.isEmpty(),
                    "Classes compiled above Java 21 (major > 65) found in shaded JAR: "
                            + tooNewBytecode.stream().limit(15).toList());
            assertTrue(missingRefs.isEmpty(),
                    "Missing relocated classes in shaded JAR (" + missingRefs.size() + "): "
                            + missingRefs.stream().limit(15).toList());
            assertTrue(paperLeaksOnSpigot.isEmpty(),
                    "Paper-only bytecode referenced outside isolated bridges (would crash Spigot/CraftBukkit): "
                            + paperLeaksOnSpigot);
        }
    }
}
