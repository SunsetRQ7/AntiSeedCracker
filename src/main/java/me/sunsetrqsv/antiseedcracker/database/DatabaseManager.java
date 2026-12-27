package me.sunsetrqsv.antiseedcracker.database;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.logging.Logger;
import java.util.stream.Collectors;

public final class DatabaseManager {

    private static final DateTimeFormatter DATE_FMT  = DateTimeFormatter.ISO_LOCAL_DATE;
    private static final String            SEP       = "\t";
    private static final int               QUEUE_CAP = 4_000;
    private static final Runnable          SHUTDOWN_WAKEUP = () -> {};

    public record AuditRecord(long timestampMs, String eventType, String playerName,
                              String worldName, String detail) {}

    private final Path   logDir;
    private final Logger log;

    private final LinkedBlockingQueue<Runnable> writeQueue = new LinkedBlockingQueue<>(QUEUE_CAP);

    private Thread           writerThread;
    private volatile boolean running = false;

    private BufferedWriter currentWriter;
    private String         currentWriterDate;

    public DatabaseManager(File dataFolder, Logger log) {
        this.logDir = dataFolder.toPath().resolve("logs");
        this.log    = log;
    }

    public void init() throws IOException {
        Files.createDirectories(logDir);
        startWriterThread();
        log.info("[AntiSeedCracker] Audit log initialised at " + logDir.toAbsolutePath());
    }

    public void close() {
        running = false;
        Thread t = writerThread;
        writerThread = null;
        if (t != null) {
            // Wake the writer cleanly via poison pill so in-flight FileChannel NIO writes are not
            // aborted with ClosedByInterruptException; fall back to interrupt only if the queue is full.
            if (!writeQueue.offer(SHUTDOWN_WAKEUP)) {
                t.interrupt();
            }
            try {
                t.join(5_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    public void logEvent(EventType type,
                         String playerUuid,
                         String playerName,
                         String worldName,
                         String detail) {
        if (!running) return;
        final long ts = System.currentTimeMillis();
        final String date = LocalDate.now(ZoneOffset.UTC).format(DATE_FMT);
        boolean offered = writeQueue.offer(
                () -> doAppend(type, playerUuid, playerName, worldName, detail, ts, date));
        if (!offered) {
            log.fine("[ASC-Log] Write queue full - event dropped: " + type);
        }
    }

    public Map<String, Long> getStats() {
        Map<String, Long> counts = new HashMap<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(logDir, "events-*.log")) {
            for (Path file : ds) {
                try (BufferedReader br = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        if (line.isBlank()) continue;
                        int first  = line.indexOf(SEP);
                        int second = first >= 0 ? line.indexOf(SEP, first + 1) : -1;
                        if (first >= 0 && second > first) {
                            counts.merge(line.substring(first + 1, second), 1L, Long::sum);
                        }
                    }
                } catch (IOException ignored) { }
            }
        } catch (IOException e) {
            log.warning("[ASC-Log] Stats scan failed: " + e.getMessage());
        }
        return counts.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .collect(Collectors.toMap(
                        Map.Entry::getKey, Map.Entry::getValue,
                        (a, b) -> a, LinkedHashMap::new));
    }

    /**
     * Returns up to {@code limit} most recent audit records across daily TSV log files, newest
     * first, using a bounded streaming tail buffer so large log files never spike heap usage.
     */
    public List<AuditRecord> getRecentEvents(int limit) {
        int capped = Math.max(1, Math.min(limit, 50));
        List<Path> files = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(logDir, "events-*.log")) {
            for (Path p : ds) files.add(p);
        } catch (IOException e) {
            log.warning("[ASC-Log] Recent logs scan failed: " + e.getMessage());
            return Collections.emptyList();
        }
        files.sort(Comparator.comparing(p -> p.getFileName().toString(), Comparator.reverseOrder()));

        List<AuditRecord> result = new ArrayList<>(capped);
        for (Path file : files) {
            int needed = capped - result.size();
            if (needed <= 0) break;
            Deque<String> tail = new ArrayDeque<>(needed);
            try (BufferedReader br = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (line.isBlank()) continue;
                    if (tail.size() == needed) {
                        tail.pollFirst();
                    }
                    tail.addLast(line);
                }
            } catch (IOException ignored) {
                continue;
            }
            Iterator<String> rev = tail.descendingIterator();
            while (rev.hasNext() && result.size() < capped) {
                String[] cols = rev.next().split(SEP, 6);
                if (cols.length >= 6) {
                    long ts;
                    try {
                        ts = Long.parseLong(cols[0]);
                    } catch (NumberFormatException ignored) {
                        ts = 0L;
                    }
                    result.add(new AuditRecord(ts, cols[1], cols[3], cols[4], cols[5]));
                }
            }
        }
        return result;
    }

    public int pruneOldEvents(int maxAgeDays) {
        long cutoffMs = System.currentTimeMillis() - ((long) maxAgeDays * 86_400_000L);
        int removed = 0;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(logDir, "events-*.log")) {
            for (Path file : ds) {
                try {
                    if (Files.getLastModifiedTime(file).toMillis() < cutoffMs) {
                        Files.deleteIfExists(file);
                        removed++;
                    }
                } catch (IOException ignored) { }
            }
        } catch (IOException e) {
            log.warning("[ASC-Log] Prune failed: " + e.getMessage());
        }
        if (removed > 0) {
            log.info("[AntiSeedCracker] Pruned " + removed + " old audit log file(s).");
        }
        return removed;
    }

    private void startWriterThread() {
        running = true;
        writerThread = new Thread(() -> {
            try {
                while (running || !writeQueue.isEmpty()) {
                    try {
                        Runnable task = writeQueue.take();
                        task.run();
                        Runnable next;
                        while ((next = writeQueue.poll()) != null) {
                            next.run();
                        }
                        flushCurrentWriter();
                    } catch (InterruptedException e) {
                        // Keep interrupt flag cleared while draining remaining NIO FileChannel writes
                        // so ClosedByInterruptException cannot drop buffered shutdown audit records.
                        Runnable remaining;
                        while ((remaining = writeQueue.poll()) != null) {
                            remaining.run();
                        }
                        flushCurrentWriter();
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            } finally {
                closeCurrentWriter();
            }
        }, "ASC-AuditLog-Writer");
        writerThread.setDaemon(true);
        writerThread.start();
    }

    private void doAppend(EventType type,
                          String uuid, String name, String world, String detail,
                          long ts, String date) {
        String line = ts              + SEP
                + type.name()         + SEP
                + sanitise(uuid)      + SEP
                + sanitise(name)      + SEP
                + sanitise(world)     + SEP
                + sanitise(detail);
        try {
            if (currentWriter == null || !date.equals(currentWriterDate)) {
                closeCurrentWriter();
                Path file = logDir.resolve("events-" + date + ".log");
                currentWriter = Files.newBufferedWriter(file, StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                currentWriterDate = date;
            }
            currentWriter.write(line);
            currentWriter.newLine();
        } catch (IOException e) {
            log.warning("[ASC-Log] Write failed: " + e.getMessage());
            closeCurrentWriter();
        }
    }

    private void flushCurrentWriter() {
        if (currentWriter != null) {
            try {
                currentWriter.flush();
            } catch (IOException e) {
                log.warning("[ASC-Log] Flush failed: " + e.getMessage());
                closeCurrentWriter();
            }
        }
    }

    private void closeCurrentWriter() {
        if (currentWriter != null) {
            try {
                currentWriter.close();
            } catch (IOException ignored) { }
            currentWriter = null;
            currentWriterDate = null;
        }
    }

    private static String sanitise(String s) {
        if (s == null) return "";
        return s.replace("\t", " ").replace("\r", "").replace("\n", " ");
    }

    public enum EventType {
        SEED_COMMAND_BLOCKED,
        LOCATE_SPOOFED,
        EYE_REDIRECTED,
        TREASURE_MAP_SCRAMBLED,
        SEED_PACKET_SPOOFED,
        END_SPIKE_PROTECTED,
        END_CITY_PROTECTED,
        ENCHANT_RNG_RANDOMIZED,
        STRUCTURE_RECON_FLAGGED,
        COMMAND_PROBING_FLAGGED,
        GLOBAL_SOUND_COORD_SPOOFED
    }
}
