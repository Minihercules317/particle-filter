package particlefilter.scan;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import particlefilter.config.PfConfig;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Particle Filter's scan settings: their own section of the config, saved where 1.3.0 reads them. */
class ScanSettingsTest {

    @TempDir
    Path dir;

    private Path load(String json) throws IOException {
        Path file = dir.resolve("particlefilter.json");
        Files.writeString(file, json);
        PfConfig.load(file);
        return file;
    }

    @Test
    void missingSettingsGetTheirDefaults() throws IOException {
        load("{}");

        assertEquals(ScanSettings.SECONDS.defaultValue(), ScanSettings.scanSeconds());
        assertEquals(ScanSettings.SOURCE_DISTANCE.defaultValue(), ScanSettings.sourceDistance());
        assertEquals(ScanSettings.MERGE_PERCENT.defaultValue(), ScanSettings.mergePercent());
        assertEquals(ScanSettings.RADIUS.defaultValue(), ScanSettings.scanRadius());
        assertEquals(ScanSettings.MAX_ZONES.defaultValue(), ScanSettings.maxZones());
        assertFalse(ScanSettings.zoneOptionsOpen());
    }

    @Test
    void settingsAreReadAndPutInRange() throws IOException {
        // Development builds of 1.3.0 had a separate Diagnostic page with its own scan length; it is ignored.
        load("""
            {"scanSeconds": 0, "diagnosticSeconds": 20, "sourceDistance": 500, "mergePercent": -5, "scanRadius": 20,
             "maxZones": 3, "zoneOptionsOpen": true}
            """);

        assertEquals(ScanSettings.SECONDS.min(), ScanSettings.scanSeconds());
        assertEquals(ScanSettings.SOURCE_DISTANCE.max(), ScanSettings.sourceDistance());
        assertEquals(ScanSettings.MERGE_PERCENT.min(), ScanSettings.mergePercent());
        assertEquals(20, ScanSettings.scanRadius());
        assertEquals(3, ScanSettings.maxZones());
        assertTrue(ScanSettings.zoneOptionsOpen());
    }

    @Test
    void settingsAreSavedAtTheTopLevelWhere130ReadsThem() throws IOException {
        Path file = load("{}");

        ScanSettings.setScanSeconds(999);
        ScanSettings.setMaxZones(4);

        String saved = Files.readString(file);
        assertEquals(ScanSettings.SECONDS.max(), ScanSettings.scanSeconds());
        assertTrue(saved.contains("\"scanSeconds\": 60"), saved);
        assertTrue(saved.contains("\"maxZones\": 4"), saved);
        load(saved);
        assertEquals(4, ScanSettings.maxZones(), "read back");
    }

    @Test
    void changingASettingIsNotARuleChange() throws IOException {
        int[] calls = {0};
        Runnable remove = PfConfig.onRulesChanged(() -> calls[0]++);
        try {
            load("{}");
            int revision = PfConfig.revision();
            ScanSettings.setScanRadius(9);
            ScanSettings.setZoneOptionsOpen(true);

            assertEquals(1, calls[0], "only the load");
            assertTrue(PfConfig.revision() > revision, "screens still see the change");
        } finally {
            remove.run();
        }
    }
}
