package me.sunsetrqsv.antiseedcracker.database;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DatabaseManagerTest {

    @Test
    void shutdownDrainsAllQueuedEventsWithoutInterruptDataLoss(@TempDir Path tempDir) throws Exception {
        DatabaseManager db = new DatabaseManager(tempDir.toFile(), Logger.getLogger("DatabaseManagerTest"));
        db.init();

        int total = 250;
        for (int i = 0; i < total; i++) {
            db.logEvent(
                    DatabaseManager.EventType.SEED_PACKET_SPOOFED,
                    "00000000-0000-0000-0000-000000000001",
                    "Tester",
                    "world",
                    "event-" + i
            );
        }
        // Immediately close while the burst is in flight; poison-pill wakeup must flush all 250 lines.
        db.close();

        Map<String, Long> stats = db.getStats();
        assertEquals(Long.valueOf(total), stats.get(DatabaseManager.EventType.SEED_PACKET_SPOOFED.name()));

        List<DatabaseManager.AuditRecord> recent = db.getRecentEvents(10);
        assertEquals(10, recent.size());
        assertEquals("event-" + (total - 1), recent.get(0).detail());
        assertTrue(recent.get(0).timestampMs() > 0L);
    }
}
