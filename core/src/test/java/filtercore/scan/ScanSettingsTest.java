package filtercore.scan;

import filtercore.config.CoreConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Scan page's settings: their own section of the config, saved where Particle Filter 1.3.0 reads them. */
class ScanSettingsTest {

    @TempDir
    Path dir;

    private Path load(String json) throws IOException {
        Path file = dir.resolve("particlefilter.json");
        Files.writeString(file, json);
        CoreConfig.load(file);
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
        Runnable remove = CoreConfig.onRulesChanged(() -> calls[0]++);
        try {
            load("{}");
            int revision = CoreConfig.revision();
            ScanSettings.setScanRadius(9);
            ScanSettings.setZoneOptionsOpen(true);

            assertEquals(1, calls[0], "only the load");
            assertTrue(CoreConfig.revision() > revision, "screens still see the change");
        } finally {
            remove.run();
        }
    }

    // ---- the whole file, with the scan settings where 1.3.0 wrote them ----

    /** A config as 1.2.0 wrote it: block entries in their own list, no switched-off entries, colors or settings. */
    private static final String FILE_120 = """
        {
          "hiddenParticles": [
            "minecraft:smoke"
          ],
          "hiddenBlocks": [
            "#minecraft:logs",
            "create:*"
          ],
          "zones": [
            {
              "id": "a",
              "name": "Zone 1",
              "world": "play.example.net",
              "dimension": "minecraft:overworld",
              "x": 0,
              "y": 60,
              "z": 0,
              "width": 4,
              "height": 3,
              "length": 6,
              "particles": [
                "ae2:energy_fx"
              ]
            }
          ],
          "mode": "ZONES"
        }""";

    /**
     * What FILE_120 is saved as since 1.3.0: block entries turned into particle entries, every default written, and the
     * zone given its color on load.
     */
    private static final String FILE_120_SAVED = """
        {
          "hiddenParticles": [
            "minecraft:smoke",
            "*@#minecraft:logs",
            "*@create:*"
          ],
          "zones": [
            {
              "id": "a",
              "name": "Zone 1",
              "world": "play.example.net",
              "dimension": "minecraft:overworld",
              "x": 0,
              "y": 60,
              "z": 0,
              "width": 4,
              "height": 3,
              "length": 6,
              "particles": [
                "ae2:energy_fx"
              ],
              "disabledParticles": [],
              "color": 0
            }
          ],
          "mode": "ZONES",
          "disabledParticles": [],
          "scanSeconds": 3,
          "sourceDistance": 6,
          "mergePercent": 50,
          "scanRadius": 6,
          "maxZones": 8,
          "zoneOptionsOpen": false,
          "walkInMenu": false,
          "zoneTracers": false
        }""";

    @Test
    void version120FileIsSavedAsSince130() throws IOException {
        // Every default is written, Particle Filter's scan settings included, so this needs its section.
        Path file = load(FILE_120);
        CoreConfig.changed();
        assertEquals(FILE_120_SAVED, Files.readString(file));
    }
}
