package filtercore.api;

import java.util.regex.Pattern;

/**
 * One kind of thing a filter hides (particles today; later block entity rendering, sounds...). Zones and the Everywhere
 * list keep entries per kind, under [id], and each kind's rules are compiled on their own.
 *
 * Every kind's entries share one grammar ({@code EntryPattern}): an id ("minecraft:smoke"), "mod:*", or "*" with a
 * source; the kind says which parts it takes. A bare "*", everything of the kind, is refused unless the kind takes it
 * in zones ([anyInZones]), and even then never applies everywhere.
 *
 * @param id          saved in the config file; lower case letters, digits and "_"
 * @param sourcePart  whether entries may name what the thing came from after "@" (particles: the block they were made
 *                    from), with "mod:*" and "#tag" for groups of sources
 * @param classNames  whether an id may also be a class name, for things that have no registered id (particles created
 *                    without a type)
 * @param anyInZones  whether a zone may list "*", hiding everything of the kind inside it (block entities: a machine
 *                    room's every renderer); never everywhere
 */
public record FilterKind(String id, boolean sourcePart, boolean classNames, boolean anyInZones) {

    private static final Pattern ID = Pattern.compile("[a-z0-9_]+");

    public FilterKind {
        if (id == null || !ID.matcher(id).matches()) throw new IllegalArgumentException("Not a valid kind id: " + id);
    }

    /** A kind that refuses a bare "*". */
    public FilterKind(String id, boolean sourcePart, boolean classNames) {
        this(id, sourcePart, classNames, false);
    }
}
