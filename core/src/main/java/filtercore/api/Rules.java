package filtercore.api;

import filtercore.filter.KindRules;

import java.util.Map;

/**
 * One kind's rules as they apply right now: its Everywhere entries and the entries of the zones in the player's world,
 * with Active rules and Show All taken into account. The core compiles them again whenever the saved rules, the world
 * or Active rules change; {@link #snapshot} is the latest compiled set, which never changes once made, so a hot path
 * reads it once and a module can tell a new one from the old by identity. While a kind's rules stay the same (another
 * kind's changed, or a zone's name), it is the same object.
 *
 * Keys and ids follow {@link EntryPattern}: [id] is the thing's own id, [key] that id with "@source" after it for kinds
 * that have a source part (otherwise the same as [id]).
 */
public interface Rules {

    /** [kind]'s rules, compiled from then on with every other kind's. Call it early (in the mod's setup). */
    static Rules of(FilterKind kind) {
        return KindRules.of(kind);
    }

    FilterKind kind();

    /** The rules compiled last. */
    Compiled snapshot();

    /** True if any rule of the kind applies (Everywhere, or a zone in this world). */
    boolean hasRules();

    /** True if the rules hide [key] (with its [id]) at [x], [y], [z]. */
    boolean hides(String id, String key, double x, double y, double z);

    /** True if an Everywhere rule hides every id coming from [source] ("*@minecraft:campfire"). */
    boolean hidesEverythingFrom(String source);

    /** True if the rule [entry] covers [key], groups and block tags included. */
    boolean entryMatches(String entry, String key);

    /** One compiled set of rules. */
    interface Compiled {
        boolean hasRules();

        /** The same as {@link Rules#hides(String, String, double, double, double)}, the id taken from [key]. */
        boolean hides(String key, double x, double y, double z);

        boolean hides(String id, String key, double x, double y, double z);

        boolean hidesEverythingFrom(String source);

        /**
         * These rules looked up ahead against every id [byId] lists (a registry's, mapped to its objects), for a hot path
         * that checks objects rather than keys: Everywhere and in each zone, the objects hidden there.
         */
        <T> ResolvedRules<T> resolve(Map<String, T> byId);
    }
}
