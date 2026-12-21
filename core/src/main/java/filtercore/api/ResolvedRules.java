package filtercore.api;

import filtercore.config.ZoneBounds;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * One kind's compiled rules looked up ahead of time against every id the kind has, for kinds whose ids are a known set
 * (registry entries such as block entity types). Checks are then set lookups, cheap enough for a hot path that runs
 * every frame. Made by {@link KindRules.Snapshot#resolve}; a new one is made whenever the snapshot is.
 *
 * Positions are tested as the zones' block boxes are: from the min corner up to, not including, the max corner.
 *
 * @param everywhere what is hidden wherever it is
 * @param zones      the zones that hide something of this kind, with what each hides
 */
public record ResolvedRules<T>(Set<T> everywhere, List<Zone<T>> zones) {

    private static final ResolvedRules<?> NONE = new ResolvedRules<>(Set.of(), List.of());

    /** Rules that hide nothing. */
    @SuppressWarnings("unchecked")
    public static <T> ResolvedRules<T> none() {
        return (ResolvedRules<T>) NONE;
    }

    /** A zone's box, in block coordinates, and what it hides. */
    public record Zone<T>(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, Set<T> hidden) {
        public boolean contains(double x, double y, double z) {
            return ZoneBounds.contains(minX, minY, minZ, maxX, maxY, maxZ, x, y, z);
        }
    }

    public boolean isEmpty() {
        return everywhere.isEmpty() && zones.isEmpty();
    }

    /** True if [thing] at the point is hidden: everywhere, or by a zone containing the point. */
    public boolean hides(T thing, double x, double y, double z) {
        if (everywhere.contains(thing)) return true;
        for (Zone<T> zone : zones) {
            if (zone.hidden.contains(thing) && zone.contains(x, y, z)) return true;
        }
        return false;
    }

    /** True if any zone of these rules contains the point. */
    public boolean inZone(double x, double y, double z) {
        for (Zone<T> zone : zones) {
            if (zone.contains(x, y, z)) return true;
        }
        return false;
    }

    /** Everything hidden somewhere: everywhere, or in some zone. */
    public Set<T> anywhere() {
        Set<T> all = new HashSet<>(everywhere);
        for (Zone<T> zone : zones) all.addAll(zone.hidden);
        return all;
    }
}
