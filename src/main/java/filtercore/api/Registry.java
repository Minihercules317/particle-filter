package filtercore.api;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * An ordered list that filter modules add to, such as their keys or menu pages ({@link ModuleRegistries}). Safe to add
 * to from any thread, since Forge builds mods in parallel; readers take {@link #all()} when they need it, never once
 * at start, so a module added later is still seen.
 *
 * Each entry has an order: lower orders come first, and entries with the same order keep the order they were added in.
 * Mods register in no fixed order, so where an entry goes among other mods' entries is set by its order alone
 * ({@link ModuleRegistries#CORE} is where the core's own entries go).
 */
public final class Registry<T> {

    /** One add, so removing it takes out that add only, even when the same entry was added twice. */
    private static final class Added<T> {
        final int order;
        final T entry;

        Added(int order, T entry) {
            this.order = order;
            this.entry = entry;
        }
    }

    private final List<Added<T>> entries = new CopyOnWriteArrayList<>();

    /** Adds [entry] at order 0, after the entries already added there. Returns what removes it again. */
    public Runnable add(T entry) {
        return add(0, entry);
    }

    /** Adds [entry] at [order], after the entries already added there. Returns what removes it again. */
    public Runnable add(int order, T entry) {
        Added<T> added = new Added<>(order, Objects.requireNonNull(entry));
        entries.add(added);
        return () -> entries.remove(added); // Added keeps Object's equals, so only this add matches
    }

    /** Every entry, lowest order first, then in the order they were added; later changes don't affect the list returned. */
    public List<T> all() {
        // sorted() is stable on a list's stream, so entries with the same order keep the order they were added in.
        return entries.stream().sorted(Comparator.comparingInt(a -> a.order)).map(a -> a.entry).toList();
    }
}
