package filtercore.filter;

import filtercore.config.ZoneBounds;
import filtercore.api.FilterKind;
import filtercore.api.Rules;
import filtercore.api.ResolvedRules;
import filtercore.api.EntryPattern;
import filtercore.config.FilterMode;
import filtercore.config.CoreConfig;
import filtercore.config.Zone;
import filtercore.api.EntryPattern.TagCheck;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One {@link FilterKind}'s rules, compiled from {@link CoreConfig} for fast checks where things of that kind appear.
 * Some of them appear off the client thread (mods spawn particles there), so checks only read the current snapshot,
 * which a rebuild replaces atomically. Each kind has its own snapshot; Active rules, Hold to Show All and the block
 * tags are shared.
 *
 * Every rule is an {@link EntryPattern}: exact entries are looked up in a set; the rest are checked in turn.
 */
public final class KindRules implements Rules {

    /** The core's log name; a logger of its own so compiling runs without the game (unit tests). */
    private static final Logger LOGGER = LoggerFactory.getLogger("Filter Core");

    /** One list of entries, compiled: exact keys, and the patterns with wildcards or tags. */
    record EntrySet(Set<String> exact, List<EntryPattern> patterns) {
        static final EntrySet EMPTY = new EntrySet(Set.of(), List.of());

        /** [entries] compiled; zone-only ones ({@link EntryPattern#isZoneOnly}) are left out unless [inZone]. */
        static EntrySet of(FilterKind kind, Collection<String> entries, boolean inZone) {
            Set<String> exact = new HashSet<>();
            List<EntryPattern> patterns = new ArrayList<>();
            for (String entry : entries) {
                EntryPattern pattern = EntryPattern.parse(kind, entry);
                if (pattern != null && pattern.isZoneOnly() && !inZone) {
                    LOGGER.warn("\"{}\" hides every {} and only works in a zone; ignoring it under everywhere", entry, kind.id());
                } else if (pattern == null) {
                    // Kept as it is, as before patterns existed: it matches a key with exactly that name, if any.
                    LOGGER.warn("Not a valid {} entry, matching it as written: {}", kind.id(), entry);
                    exact.add(entry);
                } else if (pattern.isExact()) {
                    exact.add(pattern.toString());
                } else {
                    patterns.add(pattern);
                }
            }
            return new EntrySet(Set.copyOf(exact), List.copyOf(patterns));
        }

        boolean isEmpty() {
            return exact.isEmpty() && patterns.isEmpty();
        }

        /** [key] is [id] plus "@" and [source] when it has one; [source] is null otherwise. */
        boolean hides(String id, String key, String source, TagCheck tags) {
            if (exact.contains(key) || source != null && exact.contains(id)) return true;
            for (EntryPattern pattern : patterns) {
                if (pattern.matches(id, source, tags)) return true;
            }
            return false;
        }

        /** True if everything from [source] matches, whatever its id. */
        boolean hidesEverythingFrom(String source, TagCheck tags) {
            for (EntryPattern pattern : patterns) {
                if (pattern.anyId() && pattern.matches(EntryPattern.ANY, source, tags)) return true;
            }
            return false;
        }
    }

    record ZoneBox(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, EntrySet rules) {
        boolean contains(double x, double y, double z) {
            return ZoneBounds.contains(minX, minY, minZ, maxX, maxY, maxZ, x, y, z);
        }
    }

    public record Snapshot(EntrySet everywhere, List<ZoneBox> zones, TagCheck tags) implements Rules.Compiled {
        static final Snapshot EMPTY = new Snapshot(EntrySet.EMPTY, List.of(), TagCheck.NONE);

        public boolean hasRules() {
            return !everywhere.isEmpty() || !zones.isEmpty();
        }

        public boolean hides(String key, double x, double y, double z) {
            return hides(EntryPattern.idOf(key), key, x, y, z);
        }

        /** [key] is [id] plus its source, if any; a rule for either hides it. Without a source, [key] is [id] itself. */
        public boolean hides(String id, String key, double x, double y, double z) {
            String source = id.length() == key.length() ? null : key.substring(id.length() + 1);
            if (everywhere.hides(id, key, source, tags)) return true;
            for (ZoneBox zone : zones) {
                if (zone.contains(x, y, z) && zone.rules.hides(id, key, source, tags)) return true;
            }
            return false;
        }

        public boolean hidesEverythingFrom(String source) {
            return everywhere.hidesEverythingFrom(source, tags);
        }

        /**
         * These rules looked up against every id a kind has: [byId] maps each id to what it names (a registry entry,
         * say). Ids no rule matches, and zones that match none of them, are left out. For kinds without a source part.
         */
        public <T> ResolvedRules<T> resolve(Map<String, T> byId) {
            Set<T> hiddenEverywhere = new HashSet<>();
            for (Map.Entry<String, T> e : byId.entrySet()) {
                if (everywhere.hides(e.getKey(), e.getKey(), null, tags)) hiddenEverywhere.add(e.getValue());
            }
            List<ResolvedRules.Zone<T>> resolvedZones = new ArrayList<>();
            for (ZoneBox zone : zones) {
                Set<T> hidden = new HashSet<>();
                for (Map.Entry<String, T> e : byId.entrySet()) {
                    if (zone.rules.hides(e.getKey(), e.getKey(), null, tags)) hidden.add(e.getValue());
                }
                if (!hidden.isEmpty()) {
                    resolvedZones.add(new ResolvedRules.Zone<>(zone.minX, zone.minY, zone.minZ, zone.maxX, zone.maxY, zone.maxZ, Set.copyOf(hidden)));
                }
            }
            return new ResolvedRules<>(Set.copyOf(hiddenEverywhere), List.copyOf(resolvedZones));
        }
    }

    /** Every kind's rules, by kind id. */
    private static final Map<String, KindRules> KINDS = new ConcurrentHashMap<>();
    /** True while the Hold to Show All key is held: every rule of every kind is paused without changing the saved mode. */
    private static boolean showAll;
    /** The block tags the snapshots were last compiled with. */
    private static volatile TagCheck tags = TagCheck.NONE;

    private final FilterKind kind;
    private volatile Snapshot snapshot = Snapshot.EMPTY;

    private KindRules(FilterKind kind) {
        this.kind = kind;
    }

    /**
     * [kind]'s rules, compiled from the config at once the first time they are asked for and brought up to date by every
     * {@link #rebuildAll}. Asking again for the same kind gives the same rules.
     */
    public static KindRules of(FilterKind kind) {
        KindRules rules = KINDS.get(kind.id());
        if (rules == null) rules = create(kind);
        if (!rules.kind.equals(kind)) throw new IllegalArgumentException("Two kinds with the id " + kind.id() + ": " + rules.kind + ", " + kind);
        return rules;
    }

    /**
     * Holds the same lock as {@link #rebuildAll}. Forge builds mods in parallel, so a module can make its kind's rules
     * while the core loads the config: compiled before the load's rebuild, they are rebuilt by it; after, they see the
     * loaded config.
     */
    private static synchronized KindRules create(FilterKind kind) {
        return KINDS.computeIfAbsent(kind.id(), id -> {
            KindRules created = new KindRules(kind);
            created.rebuild(tags);
            return created;
        });
    }

    /**
     * Compiles every kind's rules again, leaving out what the current {@link FilterMode} switches off. A kind whose rules
     * come out the same keeps its snapshot: another kind's rule or a zone's name isn't a change to it.
     */
    public static synchronized void rebuildAll() {
        if (tags == TagCheck.NONE) tags = new GameTags();
        for (KindRules rules : KINDS.values()) rules.rebuild(tags);
    }

    /**
     * The game's block tags may have changed (new tags, another world): forgets the answers remembered from them and
     * compiles every kind's rules again. Every kind gets a new snapshot, as "#tag" entries may answer differently.
     */
    public static synchronized void tagsChanged() {
        tags = new GameTags();
        rebuildAll();
    }

    private void rebuild(TagCheck tags) {
        FilterMode mode = showAll ? FilterMode.NONE : CoreConfig.mode();
        Snapshot compiled = compile(kind, mode, CoreConfig.hiddenEverywhere(kind), mode.zones ? CoreConfig.zonesHere() : List.of(), tags);
        if (!compiled.equals(snapshot)) snapshot = compiled;
    }

    public static boolean isShowingAll() {
        return showAll;
    }

    /** Pauses or resumes every rule of every kind; recompiles only when the state changes. */
    public static void setShowAll(boolean show) {
        if (show == showAll) return;
        showAll = show;
        rebuildAll();
    }

    /** Block tags as the compiled rules see them: from the game once compiled in a world. */
    public static TagCheck tags() {
        return tags;
    }

    /**
     * The rules of [kind] that [mode] keeps, from the switched-on entries: hidden everywhere and in the zones in the
     * current world and dimension. [tags] answers "#tag" entries.
     */
    public static Snapshot compile(FilterKind kind, FilterMode mode, List<String> everywhere, List<Zone> zonesHere, TagCheck tags) {
        List<ZoneBox> zones = new ArrayList<>();
        if (mode.zones) {
            for (Zone zone : zonesHere) {
                List<String> entries = zone.on(kind);
                if (entries.isEmpty()) continue;
                zones.add(new ZoneBox(zone.minX(), zone.minY(), zone.minZ(),
                    zone.minX() + zone.width, zone.minY() + zone.height, zone.minZ() + zone.length, EntrySet.of(kind, entries, true)));
            }
        }
        return new Snapshot(mode.global ? EntrySet.of(kind, everywhere, false) : EntrySet.EMPTY, List.copyOf(zones), tags);
    }

    public FilterKind kind() {
        return kind;
    }

    /**
     * The rules as last compiled. A rebuild replaces it with a new object only when the rules or the tags changed, so a
     * module that keeps its own form of the rules (as {@link ResolvedRules}) can tell by comparing it with the one it
     * last saw.
     */
    public Snapshot snapshot() {
        return snapshot;
    }

    /** True if any rule of this kind applies anywhere now. */
    public boolean hasRules() {
        return snapshot.hasRules();
    }

    /**
     * True if [key] is hidden everywhere, or in a zone containing the point. [key] is [id], plus its source after "@"
     * if any; rules for [id] cover every source.
     */
    public boolean hides(String id, String key, double x, double y, double z) {
        return snapshot.hides(id, key, x, y, z);
    }

    /** True if everything from [source] is hidden everywhere, whatever its id. */
    public boolean hidesEverythingFrom(String source) {
        return snapshot.hidesEverythingFrom(source);
    }

    /**
     * True if the rule [entry] covers [key], as the compiled rules would (tags answered by the game). An entry that
     * isn't a valid pattern covers the key with exactly that name, from any source or none.
     */
    public boolean entryMatches(String entry, String key) {
        return EntryPattern.entryMatches(kind, entry, key, snapshot.tags);
    }
}
