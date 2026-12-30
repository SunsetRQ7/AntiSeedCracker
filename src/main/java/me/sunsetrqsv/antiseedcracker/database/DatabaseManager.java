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
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;
import java.util.stream.Collectors;

public final class DatabaseManager {

    private static final DateTimeFormatter DATE_FMT  = DateTimeFormatter.ISO_LOCAL_DATE;
    private static final String            SEP       = "\t";
    private static final int               QUEUE_CAP = 4_000;
    private static final long              POLL_TIMEOUT_MS = 250L;

    public record AuditRecord(long timestampMs, String eventType, String playerName,
                              String worldName, String detail) {}

    private record LogEntry(EventType type, String uuid, String name, String world, String detail, long ts) {}

    private final Path   logDir;
    private final Logger log;

    private final LinkedBlockingQueue<LogEntry> writeQueue = new LinkedBlockingQueue<>(QUEUE_CAP);
    private final StringBuilder lineBuf = new StringBuilder(256);

    private volatile Thread  writerThread;
    private volatile boolean running = false;

    private BufferedWriter currentWriter;
    private String         currentWriterDate;
    private long           cachedEpochDay = Long.MIN_VALUE;
    private String         cachedDateStr;

    public DatabaseManager(File dataFolder, Logger log) {
        this.logDir = dataFolder.toPath().resolve("logs");
        this.log    = log;
    }

    public void init() throws IOException {
        Files.createDirectories(logDir);
        startWriterThread();
        log.info("Audit log initialised at " + logDir.toAbsolutePath());
    }

    public void close() {
        running = false;
        Thread t = writerThread;
        writerThread = null;
        if (t != null) {
            // Writer polls with a short timeout and checks running/isEmpty, so shutdown never needs
            // Thread#interrupt() and cannot abort in-flight FileChannel NIO writes.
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
        boolean offered = writeQueue.offer(new LogEntry(type, playerUuid, playerName, worldName, detail, ts));
        if (!offered) {
            log.fine("[ASC-Log] Write queue full - event dropped: " + type);
        }
    }

    public Map<String, Long> getStats() {
        if (!Files.isDirectory(logDir)) return Collections.emptyMap();
        Map<String, Long> counts = new HashMap<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(logDir, "events-*.log")) {
            for (Path file : ds) {
                try (BufferedReader br = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        if (line.isBlank()) continue;
                        int first  = line.indexOf(SEP);
                        int second = first >= 0 ? line.indexOf(SEP, first + 1) : -1;
                        if (first >= 0 && second > first + 1) {
                            String key = line.substring(first + 1, second).trim();
                            if (!key.isEmpty()) {
                                counts.merge(key, 1L, Long::sum);
                            }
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
        if (!Files.isDirectory(logDir)) return Collections.emptyList();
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
        if (maxAgeDays < 1 || !Files.isDirectory(logDir)) {
            return 0;
        }
        long now = System.currentTimeMillis();
        long cutoffMs = now - ((long) maxAgeDays * 86_400_000L);
        String activeTodayFile = "events-"
                + LocalDate.ofEpochDay(Math.floorDiv(now, 86_400_000L)).format(DATE_FMT)
                + ".log";
        int removed = 0;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(logDir, "events-*.log")) {
            for (Path file : ds) {
                if (activeTodayFile.equals(file.getFileName().toString())) {
                    continue;
                }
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
            log.info("Pruned " + removed + " old audit log file(s).");
        }
        return removed;
    }

    private void startWriterThread() {
        running = true;
        writerThread = new Thread(() -> {
            try {
                while (running || !writeQueue.isEmpty()) {
                    try {
                        LogEntry entry = writeQueue.poll(POLL_TIMEOUT_MS, TimeUnit.MILLISECONDS);
                        if (entry == null) {
                            continue;
                        }
                        doAppend(entry);
                        LogEntry next;
                        while ((next = writeQueue.poll()) != null) {
                            doAppend(next);
                        }
                        flushCurrentWriter();
                    } catch (InterruptedException e) {
                        // Keep interrupt flag cleared while draining remaining NIO FileChannel writes
                        // so ClosedByInterruptException cannot drop buffered shutdown audit records.
                        LogEntry remaining;
                        while ((remaining = writeQueue.poll()) != null) {
                            doAppend(remaining);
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

    private String resolveUtcDate(long ts) {
        long epochDay = Math.floorDiv(ts, 86_400_000L);
        if (epochDay != cachedEpochDay || cachedDateStr == null) {
            cachedEpochDay = epochDay;
            cachedDateStr = LocalDate.ofEpochDay(epochDay).format(DATE_FMT);
        }
        return cachedDateStr;
    }

    private void doAppend(LogEntry entry) {
        String date = resolveUtcDate(entry.ts());
        lineBuf.setLength(0);
        lineBuf.append(entry.ts()).append(SEP)
               .append(entry.type().name()).append(SEP);
        appendSanitised(lineBuf, entry.uuid());
        lineBuf.append(SEP);
        appendSanitised(lineBuf, entry.name());
        lineBuf.append(SEP);
        appendSanitised(lineBuf, entry.world());
        lineBuf.append(SEP);
        appendSanitised(lineBuf, entry.detail());
        try {
            if (currentWriter == null || !date.equals(currentWriterDate)) {
                closeCurrentWriter();
                Files.createDirectories(logDir);
                Path file = logDir.resolve("events-" + date + ".log");
                currentWriter = Files.newBufferedWriter(file, StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                currentWriterDate = date;
            }
            currentWriter.append(lineBuf);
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

    private static void appendSanitised(StringBuilder out, String s) {
        if (s == null || s.isEmpty()) return;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\t' || c == '\n') {
                out.append(' ');
            } else if (c != '\r') {
                out.append(c);
            }
        }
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
        GLOBAL_SOUND_COORD_SPOOFED,
        ANTI_ESP_SCRUBBED
    }
}
