package me.sunsetrqsv.antiseedcracker.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class UpdateCheckerTest {

    @Test
    void comparesThreeAndFourPartVersionsNumerically() {
        assertTrue(UpdateChecker.isNewerVersion("4.0.0", "3.5.0.3"));
        assertTrue(UpdateChecker.isNewerVersion("3.5.0.4", "3.5.0.3"));
        assertTrue(UpdateChecker.isNewerVersion("4.10.0", "4.2.9"));
        assertFalse(UpdateChecker.isNewerVersion("3.5.0.2", "4.0.0"));
        assertFalse(UpdateChecker.isNewerVersion("4.0.0", "4.0.0"));
        assertFalse(UpdateChecker.isNewerVersion("4.0.0.0", "4.0.0"));
    }

    @Test
    void stripsLeadingVAndPreReleaseMetadata() {
        assertTrue(UpdateChecker.isNewerVersion("v4.1.0-beta.1", "4.0.0"));
        assertFalse(UpdateChecker.isNewerVersion("v4.0.0-SNAPSHOT", "4.0.0"));
        assertFalse(UpdateChecker.isNewerVersion("4.0.0+build.12", "4.0.0"));
        assertFalse(UpdateChecker.isNewerVersion(null, "4.0.0"));
        assertFalse(UpdateChecker.isNewerVersion("4.0.0", null));
    }
}
