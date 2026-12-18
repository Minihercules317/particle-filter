package filtercore.api;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** The ordered lists filter modules add their keys, tick actions, commands, pages, settings and guide sections to. */
class RegistryTest {

    @Test
    void entriesComeBackInTheOrderTheyWereAdded() {
        Registry<String> registry = new Registry<>();
        registry.add("scan");
        registry.add("hidden");
        registry.add("zones");
        assertEquals(List.of("scan", "hidden", "zones"), registry.all());
    }

    @Test
    void lowerOrdersComeFirstWhateverTheyWereAddedIn() {
        // Mods register in no fixed order (Forge builds them in parallel), so the core's pages sit at an order of
        // their own and a module's Scan page still comes first.
        Registry<String> registry = new Registry<>();
        registry.add(100, "hidden");
        registry.add(100, "zones");
        registry.add(200, "keys");
        registry.add("scan");
        registry.add(-100, "world");
        assertEquals(List.of("world", "scan", "hidden", "zones", "keys"), registry.all());
    }

    @Test
    void entriesWithTheSameOrderKeepTheOrderTheyWereAddedIn() {
        Registry<String> registry = new Registry<>();
        registry.add(5, "b");
        registry.add(5, "a");
        registry.add(5, "c");
        assertEquals(List.of("b", "a", "c"), registry.all());
    }

    @Test
    void aRemovedEntryIsGone() {
        Registry<String> registry = new Registry<>();
        registry.add("kept");
        Runnable remove = registry.add("removed");
        registry.add("also kept");
        remove.run();
        assertEquals(List.of("kept", "also kept"), registry.all());
    }

    @Test
    void theSameEntryCanBeAddedTwiceAndRemovedOnce() {
        Registry<Runnable> registry = new Registry<>();
        Runnable action = () -> {};
        registry.add(action);
        Runnable second = registry.add(action);
        second.run();
        assertEquals(List.of(action), registry.all());
    }

    @Test
    void allIsASnapshotThatLaterChangesDontTouch() {
        Registry<String> registry = new Registry<>();
        registry.add("first");
        List<String> before = registry.all();
        registry.add("second");
        assertEquals(List.of("first"), before);
        assertThrows(UnsupportedOperationException.class, () -> before.add("third"));
    }

    @Test
    void nullIsRefused() {
        assertThrows(NullPointerException.class, () -> new Registry<String>().add(null));
    }
}
