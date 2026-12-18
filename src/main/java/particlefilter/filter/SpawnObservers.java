package particlefilter.filter;

import java.util.Arrays;

/**
 * Whatever wants to see particles as they spawn, such as a running scan. The particle engine hook tells every
 * registered observer about each particle, hidden or not, while it observes, so the hook doesn't know who is watching.
 * Asked for every particle, so it keeps the observers in a plain array and asks nothing else.
 */
public final class SpawnObservers {

    /** Sees spawns while {@link #isObserving()} is true. */
    public interface Observer {
        /** True while it wants spawns. Asked for every particle, so keep it cheap. */
        boolean isObserving();

        /**
         * A particle spawned at [x], [y], [z]. [key] is its {@link ParticleKey}; [typed] is false for particles a mod
         * made without a type (named by class); [hidden] says whether the rules hid it.
         */
        void spawned(String key, boolean typed, double x, double y, double z, boolean hidden);
    }

    private static volatile Observer[] observers = new Observer[0];

    private SpawnObservers() {}

    /** Adds [observer] after those already added. Returns what removes it again. */
    public static synchronized Runnable add(Observer observer) {
        Observer[] grown = Arrays.copyOf(observers, observers.length + 1);
        grown[grown.length - 1] = observer;
        observers = grown;
        return () -> remove(observer);
    }

    private static synchronized void remove(Observer observer) {
        observers = Arrays.stream(observers).filter(o -> o != observer).toArray(Observer[]::new);
    }

    /** True if any observer wants spawns now. */
    public static boolean anyObserving() {
        for (Observer o : observers) if (o.isObserving()) return true;
        return false;
    }

    /** Tells each observer that wants spawns now, in the order they were added. */
    public static void spawned(String key, boolean typed, double x, double y, double z, boolean hidden) {
        for (Observer o : observers) if (o.isObserving()) o.spawned(key, typed, x, y, z, hidden);
    }
}
