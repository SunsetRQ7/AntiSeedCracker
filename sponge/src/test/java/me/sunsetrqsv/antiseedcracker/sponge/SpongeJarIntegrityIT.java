package me.sunsetrqsv.antiseedcracker.sponge;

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
 * Bytecode-level integration test for {@code AntiSeedCracker-6.6.0-Sponge.jar}.
 * Verifies Java 21 bytecode ceiling (major <= 65), valid {@code META-INF/sponge_plugins.json},
 * bundled {@code :common} classes, and zero leaked Bukkit/Paper/Fabric bytecode references.
 */
final class SpongeJarIntegrityIT {

    private static final int JAVA_21_MAJOR = 65;

    @Test
    void spongeJarHasJava21BytecodeMetadataAndZeroPlatformLeaks() throws IOException {
        String jarPathProp = System.getProperty("sponge.jar");
        assertTrue(jarPathProp != null && !jarPathProp.isBlank(),
                "System property 'sponge.jar' must be configured in Gradle spongeJarTest.");
        Path jarPath = Path.of(jarPathProp);
        assertTrue(Files.isRegularFile(jarPath), "Sponge JAR not found: " + jarPath);

        Set<String> presentClasses = new HashSet<>();
        List<String> tooNewBytecode = new ArrayList<>();
        List<String> forbiddenRefs = new ArrayList<>();

        try (JarFile jar = new JarFile(jarPath.toFile())) {
            JarEntry metadata = jar.getJarEntry("META-INF/sponge_plugins.json");
            assertNotNull(metadata, "META-INF/sponge_plugins.json missing from Sponge JAR.");
            try (InputStream in = jar.getInputStream(metadata)) {
                String json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                assertTrue(json.contains("\"antiseedcracker\""), "Plugin ID missing from sponge_plugins.json.");
                assertTrue(json.contains("AntiSeedCrackerSpongePlugin"), "Entrypoint class missing from sponge_plugins.json.");
            }

            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String name = entry.getName();
                if (entry.isDirectory() || !name.endsWith(".class") || name.startsWith("META-INF/versions/")) {
                    continue;
                }
                String internalName = name.substring(0, name.length() - ".class".length());
                presentClasses.add(internalName);

                byte[] bytes;
                try (InputStream in = jar.getInputStream(entry)) {
                    bytes = in.readAllBytes();
                }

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
                    if (offset > 0 && bytes[offset - 1] == 7) {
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
                        if (ref.startsWith("org/bukkit/")
                                || ref.startsWith("io/papermc/")
                                || ref.startsWith("net/fabricmc/")) {
                            forbiddenRefs.add(internalName + " -> " + ref);
                        }
                    }
                }
            }
        }

        assertTrue(presentClasses.contains("me/sunsetrqsv/antiseedcracker/sponge/AntiSeedCrackerSpongePlugin"),
                "Sponge main class missing.");
        assertTrue(presentClasses.contains("me/sunsetrqsv/antiseedcracker/util/McVersionUtil"),
                "Shared :common McVersionUtil missing.");
        assertTrue(presentClasses.contains("me/sunsetrqsv/antiseedcracker/audit/SpongeWorldAuditor"),
                "Shared :common SpongeWorldAuditor missing.");
        assertTrue(presentClasses.contains("me/sunsetrqsv/antiseedcracker/common/PacketInterceptorSuite"),
                "Shared :common PacketInterceptorSuite missing.");
        assertTrue(tooNewBytecode.isEmpty(),
                "Classes compiled above Java 21 (major > 65): " + tooNewBytecode);
        assertTrue(forbiddenRefs.isEmpty(),
                "Forbidden Bukkit/Paper/Fabric bytecode references in Sponge JAR: " + forbiddenRefs);
    }
}
