package me.sunsetrqsv.antiseedcracker.util;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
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
    void honorsPreReleasePrecedenceAndMetadata() {
        assertTrue(UpdateChecker.isNewerVersion("v5.4.0-beta.1", "5.3.0"));
        assertTrue(UpdateChecker.isNewerVersion("5.3.0", "5.3.0-beta.1"));
        assertTrue(UpdateChecker.isNewerVersion("5.3.0", "5.3.0-SNAPSHOT"));
        assertFalse(UpdateChecker.isNewerVersion("v5.3.0-SNAPSHOT", "5.3.0"));
        assertFalse(UpdateChecker.isNewerVersion("5.3.0+build.12", "5.3.0"));
        assertFalse(UpdateChecker.isNewerVersion(null, "5.3.0"));
        assertFalse(UpdateChecker.isNewerVersion("5.3.0", null));
    }

    @Test
    void selectsLatestListedReleaseFromModrinthArray() {
        String payload = """
                [
                  {"version_number":"5.4.0-alpha.1","version_type":"alpha","status":"listed"},
                  {"version_number":"5.3.1","version_type":"release","status":"unlisted"},
                  {"version_number":"5.3.0","version_type":"release","status":"listed"},
                  {"version_number":"5.0.0","version_type":"release","status":"listed"}
                ]
                """;
        JsonArray arr = JsonParser.parseString(payload).getAsJsonArray();
        assertEquals("5.3.0", UpdateChecker.selectLatestReleaseVersion(arr));

        String onlyBeta = """
                [
                  {"version_number":"5.4.0-beta.1","version_type":"beta","status":"listed"}
                ]
                """;
        assertEquals("5.4.0-beta.1",
                UpdateChecker.selectLatestReleaseVersion(JsonParser.parseString(onlyBeta).getAsJsonArray()));
    }
}
