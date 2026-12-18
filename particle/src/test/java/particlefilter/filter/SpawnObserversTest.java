package particlefilter.filter;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The observers the particle engine hook tells about each spawn, such as a running scan. */
class SpawnObserversTest {

    private final List<Runnable> removers = new ArrayList<>();
    private final List<String> calls = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        removers.forEach(Runnable::run);
    }

    /** An observer named [name] that wants spawns while [on][0] is true, and notes each one it is told about. */
    private boolean[] observer(String name, boolean observing) {
        boolean[] on = {observing};
        removers.add(SpawnObservers.add(new SpawnObservers.Observer() {
            @Override
            public boolean isObserving() {
                return on[0];
            }

            @Override
            public void spawned(String key, boolean typed, double x, double y, double z, boolean hidden) {
                calls.add(name + ":" + key + (typed ? "" : " untyped") + " " + x + "," + y + "," + z + (hidden ? " hidden" : ""));
            }
        }));
        return on;
    }

    @Test
    void nobodyObservesWithoutObservers() {
        assertFalse(SpawnObservers.anyObserving());
        SpawnObservers.spawned("minecraft:smoke", true, 1, 2, 3, false); // no observer: nothing happens
    }

    @Test
    void anObserverIsToldOnlyWhileItObserves() {
        boolean[] scan = observer("scan", false);
        assertFalse(SpawnObservers.anyObserving());
        SpawnObservers.spawned("minecraft:smoke", true, 1, 2, 3, false);
        assertEquals(List.of(), calls);

        scan[0] = true;
        assertTrue(SpawnObservers.anyObserving());
        SpawnObservers.spawned("minecraft:block@minecraft:stone", true, 1, 2, 3, true);
        SpawnObservers.spawned("com.example.Spark", false, 4.5, 5, 6, false);
        assertEquals(List.of("scan:minecraft:block@minecraft:stone 1.0,2.0,3.0 hidden", "scan:com.example.Spark untyped 4.5,5.0,6.0"), calls);
    }

    @Test
    void observersAreToldInTheOrderTheyWereAdded() {
        observer("first", true);
        boolean[] second = observer("second", false);
        observer("third", true);
        SpawnObservers.spawned("minecraft:flame", true, 0, 0, 0, false);
        assertEquals(List.of("first:minecraft:flame 0.0,0.0,0.0", "third:minecraft:flame 0.0,0.0,0.0"), calls);

        calls.clear();
        second[0] = true;
        SpawnObservers.spawned("minecraft:flame", true, 0, 0, 0, false);
        assertEquals(List.of("first:minecraft:flame 0.0,0.0,0.0", "second:minecraft:flame 0.0,0.0,0.0", "third:minecraft:flame 0.0,0.0,0.0"), calls);
    }

    @Test
    void aRemovedObserverIsNoLongerTold() {
        observer("kept", true);
        observer("removed", true);
        removers.remove(1).run();
        SpawnObservers.spawned("minecraft:flame", true, 0, 0, 0, false);
        assertEquals(List.of("kept:minecraft:flame 0.0,0.0,0.0"), calls);

        removers.remove(0).run();
        assertFalse(SpawnObservers.anyObserving());
    }
}
