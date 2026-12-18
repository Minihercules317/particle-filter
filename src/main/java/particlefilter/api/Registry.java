package particlefilter.api;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * An ordered list that filter modules add to, such as their keys or menu pages ({@link ModuleRegistries}). Safe to add
 * to from any thread, since Forge builds mods in parallel; readers take {@link #all()} when they need it, never once
 * at start, so a module added later is still seen.
 */
public final class Registry<T> {

    /** One add, so removing it takes out that add only, even when the same entry was added twice. */
    private static final class Added<T> {
        final T entry;

        Added(T entry) {
            this.entry = entry;
        }
    }

    private final List<Added<T>> entries = new CopyOnWriteArrayList<>();

    /** Adds [entry] after those already added. Returns what removes it again. */
    public Runnable add(T entry) {
        Added<T> added = new Added<>(Objects.requireNonNull(entry));
        entries.add(added);
        return () -> entries.remove(added); // Added keeps Object's equals, so only this add matches
    }

    /** Every entry, in the order they were added; later changes don't affect the list returned. */
    public List<T> all() {
        return entries.stream().map(a -> a.entry).toList();
    }
}
