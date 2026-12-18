package particlefilter.config;

import particlefilter.api.FilterKind;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * One kind's entries in a zone or under Everywhere: those switched on (applied) and those switched off (kept in the
 * menu but not applied). Saved as {"on": [...], "off": [...]} under the kind's id.
 *
 * The particle kind is the exception: 1.3.0 saved its entries in fields of their own ("hiddenParticles",
 * "particles"...), and they stay there so the file still loads in 1.3.0 with every rule. Other kinds go in a map that
 * 1.3.0 skips, and that is left out of the file while it is empty.
 */
final class Entries {

    /** The kind whose entries 1.3.0 saved in fields of their own. */
    static final String PARTICLE_KIND = "particle";

    List<String> on = new ArrayList<>();
    List<String> off = new ArrayList<>();

    boolean isEmpty() {
        return on.isEmpty() && off.isEmpty();
    }

    /** Drops nulls (a hand-edited list can hold them) and off entries that are on too: those stay on. */
    void normalize() {
        if (on == null) on = new ArrayList<>();
        if (off == null) off = new ArrayList<>();
        normalize(on, off);
    }

    static void normalize(List<String> on, List<String> off) {
        on.removeIf(Objects::isNull);
        off.removeIf(Objects::isNull);
        off.removeAll(on);
    }

    /**
     * [byKind] cleaned up: kinds with nothing listed dropped, and particle entries (only there if written by hand) moved
     * to [particlesOn] and [particlesOff]. Null if no kind is left, so nothing is written.
     */
    static Map<String, Entries> normalize(Map<String, Entries> byKind, List<String> particlesOn, List<String> particlesOff) {
        if (byKind == null) return null;
        Entries particles = byKind.remove(PARTICLE_KIND);
        if (particles != null) {
            particles.normalize();
            for (String e : particles.on) if (!particlesOn.contains(e)) particlesOn.add(e);
            for (String e : particles.off) if (!particlesOff.contains(e)) particlesOff.add(e);
        }
        byKind.values().removeIf(Objects::isNull);
        byKind.keySet().removeIf(Objects::isNull);
        byKind.values().forEach(Entries::normalize);
        return withoutEmpty(byKind);
    }

    /** [byKind] without kinds that have nothing listed; null if none is left. */
    static Map<String, Entries> withoutEmpty(Map<String, Entries> byKind) {
        if (byKind == null) return null;
        byKind.values().removeIf(Entries::isEmpty);
        return byKind.isEmpty() ? null : byKind;
    }

    /** [kind]'s entries in [byKind], added if missing; [byKind] is created if null and handed to [store]. */
    static Entries of(Map<String, Entries> byKind, FilterKind kind, Consumer<Map<String, Entries>> store) {
        if (byKind == null) {
            byKind = new LinkedHashMap<>();
            store.accept(byKind);
        }
        return byKind.computeIfAbsent(kind.id(), k -> new Entries());
    }

    static boolean isParticles(FilterKind kind) {
        return kind.id().equals(PARTICLE_KIND);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Entries e && Objects.equals(on, e.on) && Objects.equals(off, e.off);
    }

    @Override
    public int hashCode() {
        return Objects.hash(on, off);
    }
}
