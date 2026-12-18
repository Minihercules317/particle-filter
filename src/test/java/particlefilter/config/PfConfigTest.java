package particlefilter.config;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import org.junit.jupiter.api.Test;
import particlefilter.api.FilterKind;
import particlefilter.scan.ScanSettings;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Reading config/particlefilter.json, including files written by older versions. */
class PfConfigTest {

    static {
        // The file as Particle Filter writes it, with its scan settings section.
        ScanSettings.register();
    }

    // ---- reading files ----

    @Test
    void emptyObjectGetsEveryDefault() {
        PfConfig.Data data = PfConfig.parse("{}");

        assertEquals(List.of(), data.hiddenParticles);
        assertNull(data.hiddenBlocks);
        assertEquals(List.of(), data.zones);
        assertEquals(FilterMode.ALL, data.mode);
        assertEquals(List.of(), data.disabledParticles);
        assertNull(data.disabledBlocks);
        assertFalse(data.walkInMenu);
        assertFalse(data.zoneTracers);
        assertNull(data.window);
    }

    @Test
    void emptyFileGivesNothing() {
        // load() then keeps the defaults it started with.
        assertNull(PfConfig.parse(""));
    }

    @Test
    void brokenJsonIsAnError() {
        assertThrows(JsonSyntaxException.class, () -> PfConfig.parse("{\"hiddenParticles\": [\"minecraft:smoke\""));
    }

    @Test
    void oldestFormatWithRadiusZones() {
        // The first build (commit fc72b78) stored each zone as a cube of radius r around (x, y, z).
        PfConfig.Data data = PfConfig.parse("""
            {
              "hiddenParticles": ["minecraft:smoke"],
              "hiddenBlocks": ["minecraft:stone"],
              "zones": [{
                "id": "a", "name": "Furnaces", "world": "My World", "dimension": "minecraft:overworld",
                "x": 10, "y": 64, "z": -20, "radius": 8,
                "particles": ["minecraft:flame"]
              }]
            }
            """);

        Zone zone = data.zones.get(0);
        assertEquals(List.of(17, 17, 17), List.of(zone.width, zone.height, zone.length));
        assertEquals(List.of(2, 56, -28), List.of(zone.minX(), zone.minY(), zone.minZ()));
        assertNull(zone.radius);
        assertEquals(List.of("minecraft:flame"), zone.particles);
        assertEquals(FilterMode.ALL, data.mode);
        assertEquals(List.of("minecraft:smoke", "*@minecraft:stone"), data.hiddenParticles);
    }

    @Test
    void version120Format() {
        // 1.2.0 had boxes and the Active rules mode, but no switched-off entries, colors or scan lengths.
        PfConfig.Data data = PfConfig.parse("""
            {
              "hiddenParticles": ["minecraft:smoke"],
              "hiddenBlocks": ["#minecraft:logs", "create:*"],
              "zones": [{
                "id": "a", "name": "Zone 1", "world": "play.example.net", "dimension": "minecraft:overworld",
                "x": 0, "y": 60, "z": 0, "width": 4, "height": 3, "length": 6,
                "particles": ["ae2:energy_fx"]
              }],
              "mode": "ZONES"
            }
            """);

        assertEquals(FilterMode.ZONES, data.mode);
        assertEquals(List.of("minecraft:smoke", "*@#minecraft:logs", "*@create:*"), data.hiddenParticles);
        assertNull(data.hiddenBlocks);
        Zone zone = data.zones.get(0);
        assertEquals(List.of(4, 3, 6), List.of(zone.width, zone.height, zone.length));
        assertEquals(List.of(), zone.disabledParticles);
        assertNull(zone.color); // load() gives it one
    }

    @Test
    void unknownModeFallsBackToAll() {
        // e.g. a mode added by a newer version
        assertEquals(FilterMode.ALL, PfConfig.parse("{\"mode\": \"SOMETHING_NEW\"}").mode);
    }

    @Test
    void unknownMembersAreKeptWhereTheyWere() {
        // Members a newer version, or a module that isn't installed, wrote: an older or smaller install keeps them.
        String json = """
            {"hiddenParticles": ["minecraft:smoke"], "addedLater": 5, "renderfilter": {"budget": [1, 2.50]},
             "zones": [{"id": "a", "locked": true, "particles": ["minecraft:flame"]}]}
            """;
        PfConfig.Data data = PfConfig.parse(json);

        String saved = PfConfig.toJson(data);
        JsonObject tree = JsonParser.parseString(saved).getAsJsonObject();

        assertEquals(List.of("minecraft:smoke"), data.hiddenParticles);
        assertEquals("5", tree.get("addedLater").toString());
        assertEquals("{\"budget\":[1,2.50]}", tree.get("renderfilter").toString());
        JsonObject zone = tree.getAsJsonArray("zones").get(0).getAsJsonObject();
        assertEquals("true", zone.get("locked").toString());
        assertEquals("[\"minecraft:flame\"]", zone.get("particles").toString());
        assertEquals(saved, PfConfig.toJson(PfConfig.parse(saved)));
    }

    @Test
    void membersReplacedByNewerOnesAreNotWrittenAgain() {
        PfConfig.Data data = PfConfig.parse("""
            {"diagnosticSeconds": 20, "hiddenBlocks": ["minecraft:stone"], "disabledBlocks": [],
             "zones": [{"id": "a", "radius": 2}]}
            """);

        String saved = PfConfig.toJson(data);

        // diagnosticSeconds: development builds of 1.3.0 had a separate Diagnostic page with its own scan length.
        for (String gone : List.of("diagnosticSeconds", "hiddenBlocks", "disabledBlocks", "radius")) {
            assertFalse(saved.contains(gone), gone + " in " + saved);
        }
    }

    @Test
    void entryBothOnAndOffStaysOn() {
        PfConfig.Data data = PfConfig.parse("""
            {
              "hiddenParticles": ["minecraft:smoke"], "disabledParticles": ["minecraft:smoke", "minecraft:flame"],
              "hiddenBlocks": ["minecraft:stone"], "disabledBlocks": ["minecraft:stone"]
            }
            """);

        assertEquals(List.of("minecraft:flame"), data.disabledParticles);
        assertEquals(List.of("minecraft:smoke", "*@minecraft:stone"), data.hiddenParticles);
    }

    @Test
    void nullEntriesAndZonesAreDropped() {
        // Gson reads a trailing comma in a list as one more null, so a hand edit makes these easily.
        PfConfig.Data data = PfConfig.parse("""
            {
              "hiddenParticles": ["minecraft:smoke",], "disabledParticles": [null, "minecraft:flame"],
              "hiddenBlocks": ["minecraft:stone", null],
              "zones": [null, {"id": "a", "particles": ["minecraft:smoke", null], "disabledParticles": [null]},]
            }
            """);

        assertEquals(List.of("minecraft:smoke", "*@minecraft:stone"), data.hiddenParticles);
        assertEquals(List.of("minecraft:flame"), data.disabledParticles);
        assertEquals(1, data.zones.size());
        assertEquals(List.of("minecraft:smoke"), data.zones.get(0).particles);
        assertEquals(List.of(), data.zones.get(0).disabledParticles);
    }

    @Test
    void zoneCopiedInTheFileGetsItsOwnId() {
        // Zones are looked up by id, so a copy pasted in the file must not share the original's.
        PfConfig.Data data = PfConfig.parse("""
            {"zones": [{"id": "a", "name": "First"}, {"id": "a", "name": "Copy"}, {"id": "b"}, {"id": "a"}]}
            """);

        assertEquals("a", data.zones.get(0).id);
        assertEquals("b", data.zones.get(2).id);
        assertEquals(4, data.zones.stream().map(z -> z.id).distinct().count());
    }

    // ---- block entries from before 1.3.0 ----

    @Test
    void blockEntriesBecomeEntriesForEverythingMadeFromThem() {
        PfConfig.Data data = PfConfig.parse("""
            {
              "hiddenParticles": ["*@minecraft:dirt"],
              "hiddenBlocks": ["minecraft:stone", " geore:* ", "#c:ores", "minecraft:dirt", ""],
              "disabledBlocks": ["minecraft:glass"]
            }
            """);

        assertEquals(List.of("*@minecraft:dirt", "*@minecraft:stone", "*@geore:*", "*@#c:ores"), data.hiddenParticles);
        assertEquals(List.of("*@minecraft:glass"), data.disabledParticles);
        assertNull(data.hiddenBlocks);
        assertNull(data.disabledBlocks);
    }

    @Test
    void invalidBlockEntryIsKeptAsWrittenSoItCanBeDeleted() {
        PfConfig.Data data = PfConfig.parse("{\"hiddenBlocks\": [\"Minecraft:Stone\"]}");

        assertEquals(List.of("*@Minecraft:Stone"), data.hiddenParticles);
    }

    @Test
    void blockListsAreNotWrittenAgain() {
        String saved = PfConfig.toJson(PfConfig.parse("{\"hiddenBlocks\": [\"minecraft:stone\"], \"disabledBlocks\": []}"));

        assertFalse(saved.contains("hiddenBlocks"), saved);
        assertFalse(saved.contains("disabledBlocks"), saved);
        assertTrue(saved.contains("*@minecraft:stone"), saved);
    }

    @Test
    void windowReadsBackAndAnEmptyOneIsDropped() {
        assertEquals(new PfConfig.Window(10, 20, 500, 300),
            PfConfig.parse("{\"window\": {\"x\": 10, \"y\": 20, \"width\": 500, \"height\": 300}}").window);
        assertNull(PfConfig.parse("{\"window\": {\"x\": 10}}").window);
    }

    @Test
    void configScreenSettingsReadBack() {
        PfConfig.Data data = PfConfig.parse("{\"walkInMenu\": true, \"zoneTracers\": true}");

        assertTrue(data.walkInMenu);
        assertTrue(data.zoneTracers);
    }

    @Test
    void savedFileReadsBackTheSame() {
        PfConfig.Data data = PfConfig.parse("""
            {
              "hiddenParticles": ["minecraft:smoke"], "disabledParticles": ["minecraft:flame"],
              "zones": [{"id": "a", "x": 3, "y": 4, "z": 5, "width": 2, "height": 2, "length": 2, "color": 3}],
              "mode": "EVERYWHERE", "scanSeconds": 10
            }
            """);

        String saved = PfConfig.toJson(data);

        assertEquals(saved, PfConfig.toJson(PfConfig.parse(saved)));
    }

    // ---- files from 1.3.0, the last particle-only version ----

    /** A config as 1.3.0 wrote it: every field, a zone with entries switched on and off, and one with none. */
    private static final String FILE_130 = """
        {
          "hiddenParticles": [
            "minecraft:smoke",
            "geore:*",
            "*@#c:ores"
          ],
          "zones": [
            {
              "id": "0b9a9c2e-1d7e-4c38-9a59-4f1c2e8d7a11",
              "name": "Furnaces",
              "world": "New World",
              "dimension": "minecraft:overworld",
              "x": 12,
              "y": 64,
              "z": -30,
              "width": 9,
              "height": 5,
              "length": 9,
              "particles": [
                "minecraft:flame",
                "minecraft:block@minecraft:stone"
              ],
              "disabledParticles": [
                "net.minecraft.client.particle.TerrainParticle"
              ],
              "color": 2
            },
            {
              "id": "5d1f0e7a-8c2b-4b6e-9f3a-2e7c1d9b4a60",
              "name": "Zone 2",
              "world": "Other World",
              "dimension": "minecraft:the_nether",
              "x": 0,
              "y": 30,
              "z": 0,
              "width": 3,
              "height": 2,
              "length": 3,
              "particles": [],
              "disabledParticles": [],
              "color": 0
            }
          ],
          "mode": "ZONES",
          "disabledParticles": [
            "minecraft:large_smoke"
          ],
          "scanSeconds": 5,
          "sourceDistance": 6,
          "mergePercent": 50,
          "scanRadius": 8,
          "maxZones": 8,
          "zoneOptionsOpen": true,
          "walkInMenu": false,
          "zoneTracers": true,
          "window": {
            "x": 140,
            "y": 110,
            "width": 500,
            "height": 250
          }
        }""";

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

    /** What FILE_120 is saved as since 1.3.0: block entries turned into particle entries, and every default written. */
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
              "disabledParticles": []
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
    void version120FileIsSavedAsSince130() {
        assertEquals(FILE_120_SAVED, PfConfig.toJson(PfConfig.parse(FILE_120)));
    }

    @Test
    void version130FileIsSavedAgainExactlyAsItWas() {
        // Particle entries stay where 1.3.0 reads them, and nothing new is written while no other kind has entries,
        // so going back to 1.3.0 keeps every rule.
        assertEquals(FILE_130, PfConfig.toJson(PfConfig.parse(FILE_130)));
    }

    // ---- entries of other kinds ----

    private static final FilterKind PLAIN = new FilterKind("plain", false, false);

    @Test
    void otherKindsAreSavedBesideTheVersion130FieldsAndReadBack() {
        // Kinds no installed mod adds are kept too: the config never asks which kinds exist.
        PfConfig.Data data = PfConfig.parse(FILE_130);
        data.on(PLAIN).add("create:belt");
        data.off(PLAIN).add("create:*");
        data.zones.get(0).on(PLAIN).add("mekanism:*");

        String saved = PfConfig.toJson(data);
        PfConfig.Data read = PfConfig.parse(saved);

        assertEquals(List.of("create:belt"), read.on(PLAIN));
        assertEquals(List.of("create:*"), read.off(PLAIN));
        assertEquals(List.of("mekanism:*"), read.zones.get(0).on(PLAIN));
        assertEquals(List.of("minecraft:smoke", "geore:*", "*@#c:ores"), read.hiddenParticles);
        assertEquals(List.of("minecraft:flame", "minecraft:block@minecraft:stone"), read.zones.get(0).particles);
        assertEquals(saved, PfConfig.toJson(read));
    }

    @Test
    void otherKindsHaveTheirOwnMembersSoVersion130SkipsThem() {
        PfConfig.Data data = PfConfig.parse("{}");
        data.on(PLAIN).add("create:belt");
        Zone zone = new Zone();
        zone.on(PLAIN).add("mekanism:*");
        data.zones.add(zone);

        JsonObject saved = JsonParser.parseString(PfConfig.toJson(data)).getAsJsonObject();

        assertEquals("[\"create:belt\"]", saved.getAsJsonObject("everywhere").getAsJsonObject("plain").get("on").toString());
        assertEquals("[]", saved.get("hiddenParticles").toString());
        JsonObject savedZone = saved.getAsJsonArray("zones").get(0).getAsJsonObject();
        assertEquals("[\"mekanism:*\"]", savedZone.getAsJsonObject("entries").getAsJsonObject("plain").get("on").toString());
        assertEquals("[]", savedZone.get("particles").toString());
    }

    @Test
    void kindsWithNothingListedAreNotWritten() {
        PfConfig.Data data = PfConfig.parse("""
            {"everywhere": {"plain": {"on": [], "off": []}}, "zones": [{"id": "a", "entries": {"plain": {}}}]}
            """);
        data.on(PLAIN).add("create:belt");
        data.on(PLAIN).clear();
        data.zones.get(0).on(PLAIN).add("create:belt");
        data.zones.get(0).on(PLAIN).remove("create:belt");

        String saved = PfConfig.toJson(data);

        assertFalse(saved.contains("everywhere"), saved);
        assertFalse(saved.contains("entries"), saved);
    }

    @Test
    void everywhereParticleEntriesListedByKindJoinTheVersion130Lists() {
        PfConfig.Data data = PfConfig.parse("""
            {"hiddenParticles": ["minecraft:smoke"], "everywhere": {"particle": {"on": ["minecraft:flame"]}}}
            """);

        assertEquals(List.of("minecraft:smoke", "minecraft:flame"), data.hiddenParticles);
        assertFalse(PfConfig.toJson(data).contains("everywhere"));
    }

    // ---- outline colors ----

    private static Zone zone(String world, int minX, Integer color) {
        Zone zone = new Zone();
        zone.world = world;
        zone.dimension = "minecraft:overworld";
        zone.setBox(minX, 0, 0, 4, 4, 4);
        zone.color = color;
        return zone;
    }

    @Test
    void zonesWithValidColorsKeepThem() {
        Zone a = zone("w", 0, 5);
        Zone b = zone("w", 100, 5);

        PfConfig.assignColors(List.of(a, b));

        assertEquals(5, a.color);
        assertEquals(5, b.color); // far apart, so sharing a color is fine
    }

    @Test
    void touchingZonesWithTheSameColorAreSplitAndTheEarlierKeepsIt() {
        Zone a = zone("w", 0, 2);
        Zone b = zone("w", 4, 2);

        PfConfig.assignColors(List.of(a, b));

        assertEquals(2, a.color);
        assertNotEquals(2, b.color);
    }

    @Test
    void zoneWithoutColorGetsTheLeastUsedOne() {
        Zone a = zone("w", 0, 0);
        Zone b = zone("w", 100, 1);
        Zone c = zone("w", 200, null);

        PfConfig.assignColors(List.of(a, b, c));

        assertEquals(2, c.color);
    }

    @Test
    void colorOutOfRangeIsReplaced() {
        Zone a = zone("w", 0, Zone.COLOR_COUNT);
        Zone b = zone("w", 100, -1);

        PfConfig.assignColors(List.of(a, b));

        assertEquals(0, a.color);
        assertEquals(1, b.color);
    }

    @Test
    void zonesInOtherWorldsDoNotCount() {
        Zone a = zone("other", 0, 0);
        Zone b = zone("w", 0, 0);

        PfConfig.assignColors(List.of(a, b));

        assertEquals(0, b.color); // same place and color, but a different world
    }

    @Test
    void whenEveryColorTouchesTheZoneItTakesTheLeastUsed() {
        // Eight zones around one spot, one of each color, plus a second zone of color 0 far away.
        List<Zone> zones = new java.util.ArrayList<>();
        for (int c = 0; c < Zone.COLOR_COUNT; c++) {
            Zone z = new Zone();
            z.world = "w";
            z.dimension = "minecraft:overworld";
            z.setBox(c, 0, 0, 1, 1, 1);
            z.color = c;
            zones.add(z);
        }
        zones.add(zone("w", 100, 0));
        Zone middle = new Zone();
        middle.world = "w";
        middle.dimension = "minecraft:overworld";
        middle.setBox(0, 0, 0, Zone.COLOR_COUNT, 1, 1);
        zones.add(middle);

        PfConfig.assignColors(zones);

        assertEquals(1, middle.color);
    }
}
