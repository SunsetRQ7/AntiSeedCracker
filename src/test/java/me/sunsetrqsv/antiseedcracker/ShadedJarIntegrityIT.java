package me.sunsetrqsv.antiseedcracker;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.PoolEntry;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Bytecode-level integration tests run by {@code maven-failsafe-plugin} in the {@code verify} phase.
 * Uses Java 25 {@link ClassFile} API to verify:
 * 1. Every relocated class reference under {@code me/sunsetrqsv/antiseedcracker/lib/} exists in the shaded JAR.
 * 2. Zero unshaded PacketEvents, bStats, or Adventure classes leaked.
 * 3. Spigot/CraftBukkit isolation: no core plugin class outside explicitly guarded Paper bridge classes
 *    references {@code io/papermc/} or {@code com/destroystokyo/} bytecode types.
 */
final class ShadedJarIntegrityIT {

    private static final String SHADED_LIB_PREFIX = "me/sunsetrqsv/antiseedcracker/lib/";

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
    void shadedJarHasZeroMissingRelocatedReferencesZeroLeaksAndSpigotIsolation() throws IOException {
        String jarPathProp = System.getProperty("shaded.jar");
        assertTrue(jarPathProp != null && !jarPathProp.isBlank(),
                "System property 'shaded.jar' must be configured in maven-failsafe-plugin.");
        Path jarPath = Path.of(jarPathProp);
        assertTrue(Files.isRegularFile(jarPath), "Shaded JAR not found: " + jarPath);

        Set<String> presentClasses = new HashSet<>();
        List<String> unshadedLeaks = new ArrayList<>();

        try (JarFile jar = new JarFile(jarPath.toFile())) {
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
            ClassFile cf = ClassFile.of();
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
                ClassModel model = cf.parse(bytes);
                for (PoolEntry poolEntry : model.constantPool()) {
                    if (poolEntry instanceof ClassEntry classEntry) {
                        String ref = classEntry.asInternalName();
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

            assertTrue(missingRefs.isEmpty(),
                    "Missing relocated classes in shaded JAR (" + missingRefs.size() + "): "
                            + missingRefs.stream().limit(15).toList());
            assertTrue(paperLeaksOnSpigot.isEmpty(),
                    "Paper-only bytecode referenced outside isolated bridges (would crash Spigot/CraftBukkit): "
                            + paperLeaksOnSpigot);
        }
    }
}
