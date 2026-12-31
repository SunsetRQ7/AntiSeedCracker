package me.sunsetrqsv.antiseedcracker.report;

import me.sunsetrqsv.antiseedcracker.audit.WorldConfigAuditor;
import me.sunsetrqsv.antiseedcracker.report.DiagnosticReportGenerator.GeneratedBundle;
import me.sunsetrqsv.antiseedcracker.report.DiagnosticReportGenerator.ReportSnapshot;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier.CheckResult;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier.EvidenceSource;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier.Status;
import me.sunsetrqsv.antiseedcracker.verify.ProtectionVerifier.VerificationReport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

final class DiagnosticReportGeneratorTest {

    @Test
    void escapesStoredXssStripsBidiControlsAndIncludesStrictCsp() {
        String xssSummary = "<script>alert('xss')</script>\u202E\u00A7cEvil\"&'";
        CheckResult malicious = new CheckResult(
                "test_check", "Test <img src=x onerror=alert(1)>", Status.WARNING,
                EvidenceSource.RUNTIME_PROBE, 120L, xssSummary);
        VerificationReport vr = new VerificationReport(List.of(malicious), 120L, 0, 1, 1, 0, 0);
        ReportSnapshot snap = new ReportSnapshot(
                "deadbeef", "2026-12-27T12:00:00Z", "Folia", "26.4.1", 25, true,
                "11-50", "5.5.0", true, List.of("ViaVersion"), vr, null, Map.of("SEED_COMMAND_BLOCKED", 3L));

        String html = DiagnosticReportGenerator.renderHtml(snap);
        assertTrue(html.contains("Content-Security-Policy"));
        assertTrue(html.contains("default-src 'none'"));
        assertFalse(html.contains("<script>"));
        assertFalse(html.contains("<img src=x"));
        assertFalse(html.contains("\u202E"));
        assertTrue(html.contains("&lt;script&gt;alert(&#x27;xss&#x27;)&lt;/script&gt;"));

        String json = DiagnosticReportGenerator.renderJson(snap);
        assertTrue(json.contains("\"redaction_profile\": \"strict_public_github\""));
        assertFalse(json.contains("\u202E"));
        assertFalse(json.contains("secret.key"));
    }

    @Test
    void writesAtomicBundlesAndRotatesToMax10Bundles(@TempDir Path tempDir) throws Exception {
        Path reportsDir = tempDir.resolve("reports");
        var audit = new WorldConfigAuditor.AuditReport(
                false, 22, 0, List.of(), true, true, true, true, 2, false, false, false, 261, true, false, false, true);
        VerificationReport vr = new VerificationReport(List.of(
                new CheckResult("hashed_seed", "Hashed Seed", Status.PASS_NATIVE, EvidenceSource.RUNTIME_PROBE, 50L, "Native 26.4+")
        ), 50L, 1, 1, 0, 0, 0);

        for (int i = 0; i < 12; i++) {
            ReportSnapshot snap = new ReportSnapshot(
                    String.format("%08x", i + 1), "2026-12-27T12:00:00Z", "Paper", "26.4.1", 25, true,
                    "1-10", "5.5.0", true, List.of(), vr, audit, Map.of());
            GeneratedBundle bundle = DiagnosticReportGenerator.writeBundle(reportsDir, snap);
            assertTrue(bundle.jsonBytes() > 0 && bundle.jsonBytes() < DiagnosticReportGenerator.MAX_JSON_BYTES);
            assertTrue(bundle.htmlBytes() > 0 && bundle.htmlBytes() < DiagnosticReportGenerator.MAX_HTML_BYTES);
            assertTrue(bundle.relativeJsonPath().startsWith("reports/report-"));
            assertTrue(bundle.relativeHtmlPath().startsWith("reports/report-"));
        }

        long fileCount;
        try (var s = Files.list(reportsDir)) {
            fileCount = s.count();
        }
        assertTrue(fileCount <= DiagnosticReportGenerator.MAX_REPORT_BUNDLES * 2L,
                "Expected rotation cap of 20 files, found " + fileCount);
    }

    @Test
    void bucketsPlayerCountsWithoutLeakingExactNumbers() {
        assertEquals("0", DiagnosticReportGenerator.bucketPlayerCount(0));
        assertEquals("1-10", DiagnosticReportGenerator.bucketPlayerCount(7));
        assertEquals("11-50", DiagnosticReportGenerator.bucketPlayerCount(32));
        assertEquals("51-100", DiagnosticReportGenerator.bucketPlayerCount(88));
        assertEquals("100+", DiagnosticReportGenerator.bucketPlayerCount(250));
    }
}
