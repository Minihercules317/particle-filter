package filtercore.world;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The current world and dimension, and the event fired when they change. */
class WorldKeyTest {

    private final List<String> calls = new ArrayList<>();
    private final List<Runnable> unsubscribe = new ArrayList<>();

    @BeforeEach
    void outsideAWorld() {
        WorldKey.set(null, null);
    }

    @AfterEach
    void cleanUp() {
        unsubscribe.forEach(Runnable::run);
        WorldKey.set(null, null);
    }

    private void listen(String name) {
        unsubscribe.add(WorldKey.onChange(change -> calls.add(name + ":" + change.world() + "/" + change.dimension())));
    }

    @Test
    void joiningAWorldChangesWorldAndDimension() {
        WorldKey.Change change = WorldKey.set("play.example.net", "minecraft:overworld");

        assertEquals("play.example.net", WorldKey.world());
        assertEquals("minecraft:overworld", WorldKey.dimension());
        assertTrue(WorldKey.inWorld());
        assertTrue(change.worldChanged());
        assertTrue(change.dimensionChanged());
        assertNull(change.oldWorld());
    }

    @Test
    void listenersRunOnceEachInTheOrderTheyWereAdded() {
        listen("first");
        listen("second");

        WorldKey.set("w", "minecraft:overworld");

        assertEquals(List.of("first:w/minecraft:overworld", "second:w/minecraft:overworld"), calls);
    }

    @Test
    void anotherDimensionInTheSameWorldIsNotANewWorld() {
        WorldKey.set("w", "minecraft:overworld");

        WorldKey.Change change = WorldKey.set("w", "minecraft:the_nether");

        assertFalse(change.worldChanged());
        assertTrue(change.dimensionChanged());
        assertEquals("minecraft:overworld", change.oldDimension());
    }

    @Test
    void sameWorldAndDimensionChangeNothing() {
        WorldKey.set("w", "minecraft:overworld");
        listen("listener");

        assertNull(WorldKey.set("w", "minecraft:overworld", () -> "old name"));

        assertEquals(List.of(), calls);
    }

    @Test
    void leavingAWorldIsAChange() {
        WorldKey.set("w", "minecraft:overworld");
        listen("listener");

        WorldKey.Change change = WorldKey.set(null, null);

        assertTrue(change.worldChanged());
        assertFalse(WorldKey.inWorld());
        assertEquals(List.of("listener:null/null"), calls);
    }

    @Test
    void removedListenerIsNotCalled() {
        Runnable remove = WorldKey.onChange(change -> calls.add("removed"));
        remove.run();

        WorldKey.set("w", "minecraft:overworld");

        assertEquals(List.of(), calls);
    }

    @Test
    void theLegacyKeyIsPassedOn() {
        WorldKey.Change change = WorldKey.set("My World (1)", "minecraft:overworld", () -> "My World");

        assertEquals("My World", change.legacyKey());
    }

    @Test
    void theLegacyKeyIsWorkedOutOnlyWhenTheWorldChanges() {
        // Working it out looks at the disk, and the game sets the world every tick.
        List<String> asked = new ArrayList<>();
        java.util.function.Supplier<String> legacyKey = () -> {
            asked.add("asked");
            return "My World";
        };

        WorldKey.set("My World (1)", "minecraft:overworld", legacyKey);
        WorldKey.set("My World (1)", "minecraft:overworld", legacyKey);
        WorldKey.Change dimension = WorldKey.set("My World (1)", "minecraft:the_nether", legacyKey);

        assertEquals(1, asked.size());
        assertNull(dimension.legacyKey());
    }

    // ---- the key singleplayer zones had before 1.3.0 ----

    @TempDir
    Path saves;

    @Test
    void aSaveNamedLikeItsFolderHasNothingToMove() {
        assertNull(WorldKey.legacyKey(saves.resolve("My World"), "My World"));
    }

    @Test
    void aSaveWhoseNameDiffersFromItsFolderMovesItsZones() {
        assertEquals("My World", WorldKey.legacyKey(saves.resolve("My World (1)"), "My World"));
    }

    @Test
    void zonesKeyedByAnotherSavesFolderNameStayWithThatSave() throws IOException {
        Files.createDirectory(saves.resolve("My World"));

        assertNull(WorldKey.legacyKey(saves.resolve("My World (1)"), "My World"));
    }

    @Test
    void noNameHasNothingToMove() {
        assertNull(WorldKey.legacyKey(saves.resolve("My World"), null));
    }

    @Test
    void aNameNoFolderCouldHaveStillMoves() {
        // No other save can own zones under a name the file system refuses.
        assertEquals("a\0b", WorldKey.legacyKey(saves.resolve("World"), "a\0b"));
    }

    // ---- the key of a server ----

    @Test
    void aServerIsKnownByItsAddress() {
        WorldKey.Change change = WorldKey.setServer("play.example.net", "My favorite server", false, "minecraft:overworld");

        assertEquals("play.example.net", change.world());
        assertEquals("minecraft:overworld", change.dimension());
        assertNull(change.legacyKey());
    }

    @Test
    void aLanWorldKeepsItsKeyWhenItsAddressChanges() {
        // Each time a world is opened to LAN it gets another port, and its host may get another address.
        String monday = WorldKey.setServer("192.168.1.5:54321", "Steve - My World", true, "minecraft:overworld").world();
        WorldKey.set(null, null);
        String tuesday = WorldKey.setServer("192.168.1.7:61234", "Steve - My World", true, "minecraft:overworld").world();

        assertEquals("LAN: Steve - My World", monday);
        assertEquals(monday, tuesday);
    }

    @Test
    void aLanWorldsZonesMoveFromItsAddress() {
        assertEquals("192.168.1.5:54321", WorldKey.setServer("192.168.1.5:54321", "Steve - My World", true, "minecraft:overworld").legacyKey());
    }
}
