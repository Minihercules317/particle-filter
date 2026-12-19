package filtercore.filter;

import filtercore.api.FilterKind;

import java.util.regex.Pattern;

/**
 * A rule's entry, for any {@link FilterKind}, matched against keys: "id", or "id@source" for a thing that came from
 * something (for particles, the block one was made from).
 *
 * The id part is an id ("minecraft:smoke"), a class name if the kind takes them, "mod:*" for every id of a mod, or "*"
 * for any id: with a source part, or alone for a kind taking it in zones ({@link FilterKind#anyInZones}; then it is
 * zone-only, {@link #isZoneOnly}). The source part, when present and the kind takes one, limits the entry to
 * things from that source: an id ("minecraft:stone"), "mod:*" for every source of a mod, or "#tag" for the sources in a
 * tag. Without a source part, an entry matches the id from any source or none.
 *
 * Particle examples: "geore:*" (every particle GeOre adds), "minecraft:block@geore:*" (block dust from GeOre's blocks),
 * "*@geore:*" (anything made from GeOre's blocks), "*@#c:ores" (anything made from ores).
 *
 * Ids without a namespace get "minecraft:", as in the game, except class names (which contain dots).
 */
public record EntryPattern(String id, String source) {

    /** Any id, for {@link #id}. */
    public static final String ANY = "*";
    /** Between the id and the source, in keys and entries. Neither ids nor class names contain it. */
    public static final char SOURCE = '@';
    private static final String WILDCARD = ":*";
    private static final char TAG = '#';

    /** Characters allowed in a namespace or path; class names may also have "$". */
    private static final Pattern ID = Pattern.compile("[a-z0-9_.\\-]+(:[a-z0-9_.\\-/]+)?");
    private static final Pattern NAMESPACE = Pattern.compile("[a-z0-9_.\\-]+");
    private static final Pattern CLASS_NAME = Pattern.compile("[A-Za-z0-9_$.]+");

    /** Whether a source is in a tag: (source id, tag id without "#") → true if it is. */
    @FunctionalInterface
    public interface TagCheck {
        boolean inTag(String sourceId, String tagId);

        TagCheck NONE = (source, tag) -> false;
    }

    /** The id part of [key]: the same string if it names no source. */
    public static String idOf(String key) {
        int at = key.indexOf(SOURCE);
        return at < 0 ? key : key.substring(0, at);
    }

    /** The source part of [key], or null if it names none. */
    public static String sourceOf(String key) {
        int at = key.indexOf(SOURCE);
        return at < 0 ? null : key.substring(at + 1);
    }

    /** [entry] as a pattern of [kind], with namespaces filled in, or null if it isn't a valid entry of that kind. */
    public static EntryPattern parse(FilterKind kind, String entry) {
        if (entry == null) return null;
        String s = entry.trim();
        if (s.isEmpty()) return null;
        int at = s.indexOf(SOURCE);
        if (at >= 0 && !kind.sourcePart()) return null;
        String id = idPart(kind, at < 0 ? s : s.substring(0, at));
        if (id == null) return null;
        String source = null;
        if (at >= 0) {
            source = sourcePart(s.substring(at + 1));
            if (source == null) return null;
        } else if (id.equals(ANY) && !kind.anyInZones()) {
            return null; // would hide everything of the kind
        }
        return new EntryPattern(id, source);
    }

    /**
     * The entry matching everything from [source] (a source id, "mod:*" or "#tag"): "*@minecraft:stone". A source that
     * isn't valid is kept as written after "*@", so it stays listed and can be fixed or deleted.
     */
    public static String everythingFrom(String source) {
        String s = source.trim();
        String parsed = sourcePart(s);
        return ANY + SOURCE + (parsed == null ? s : parsed);
    }

    private static String idPart(FilterKind kind, String s) {
        if (s.equals(ANY)) return ANY;
        if (s.endsWith(WILDCARD)) return namespaceWildcard(s);
        if (s.contains("*") || s.indexOf(TAG) >= 0) return null;
        if (kind.classNames() && s.contains(".") && !s.contains(":")) return CLASS_NAME.matcher(s).matches() ? s : null;
        return id(s);
    }

    private static String sourcePart(String s) {
        if (s.endsWith(WILDCARD)) return namespaceWildcard(s);
        if (s.contains("*")) return null;
        if (s.indexOf(TAG) == 0) {
            String tag = id(s.substring(1));
            return tag == null ? null : TAG + tag;
        }
        return id(s);
    }

    private static String namespaceWildcard(String s) {
        String namespace = s.substring(0, s.length() - WILDCARD.length());
        return NAMESPACE.matcher(namespace).matches() ? namespace + WILDCARD : null;
    }

    private static String id(String s) {
        if (!ID.matcher(s).matches()) return null;
        return s.contains(":") ? s : "minecraft:" + s;
    }

    /** True if this is a plain key: no wildcard, no tag. Such entries are looked up directly. */
    public boolean isExact() {
        return !id.equals(ANY) && !id.endsWith(WILDCARD) && (source == null || !source.endsWith(WILDCARD) && source.charAt(0) != TAG);
    }

    /** True for a bare "*": everything of the kind, which only a zone may hide. */
    public boolean isZoneOnly() {
        return id.equals(ANY) && source == null;
    }

    /** True if [entry] reads as a zone-only entry of [kind] ({@link #isZoneOnly}). */
    public static boolean isZoneOnly(FilterKind kind, String entry) {
        EntryPattern pattern = parse(kind, entry);
        return pattern != null && pattern.isZoneOnly();
    }

    /** True if this matches everything from a source it matches, whatever the id. */
    public boolean anyId() {
        return id.equals(ANY);
    }

    /** The mod a "mod:*" id part names, or null. */
    public String idNamespace() {
        return id.endsWith(WILDCARD) ? id.substring(0, id.length() - WILDCARD.length()) : null;
    }

    /** The mod a "mod:*" source part names, or null. */
    public String sourceNamespace() {
        return source != null && source.endsWith(WILDCARD) ? source.substring(0, source.length() - WILDCARD.length()) : null;
    }

    /** The tag a "#tag" source part names (without "#"), or null. */
    public String sourceTag() {
        return source != null && source.charAt(0) == TAG ? source.substring(1) : null;
    }

    /** True if the id [keyId] from [sourceId] (null when from no source) matches. */
    public boolean matches(String keyId, String sourceId, TagCheck tags) {
        if (!matchesId(keyId)) return false;
        if (source == null) return true;
        if (sourceId == null) return false;
        String tag = sourceTag();
        if (tag != null) return tags.inTag(sourceId, tag);
        String namespace = sourceNamespace();
        return namespace != null ? inNamespace(sourceId, namespace) : source.equals(sourceId);
    }

    /** True if [key] (an id, with its source after "@" if any) matches. */
    public boolean matches(String key, TagCheck tags) {
        return matches(idOf(key), sourceOf(key), tags);
    }

    private boolean matchesId(String keyId) {
        if (id.equals(ANY)) return true;
        String namespace = idNamespace();
        return namespace != null ? inNamespace(keyId, namespace) : id.equals(keyId);
    }

    private static boolean inNamespace(String id, String namespace) {
        return id.length() > namespace.length() && id.startsWith(namespace) && id.charAt(namespace.length()) == ':';
    }

    /**
     * True if every key [other] matches, this matches too, now and for keys not yet seen: "geore:*" covers
     * "geore:sparkle", "*@geore:*" covers "minecraft:block@geore:ruby_ore". A tag covers a source id in it ([tags]), but
     * never a mod's sources or another tag.
     */
    public boolean covers(EntryPattern other, TagCheck tags) {
        if (!coversId(other)) return false;
        if (source == null) return true;
        if (other.source == null) return false;
        if (source.equals(other.source)) return true;
        boolean otherIsOne = other.sourceNamespace() == null && other.sourceTag() == null;
        String namespace = sourceNamespace();
        if (namespace != null) return otherIsOne && inNamespace(other.source, namespace);
        String tag = sourceTag();
        return tag != null && otherIsOne && tags.inTag(other.source, tag);
    }

    private boolean coversId(EntryPattern other) {
        if (id.equals(ANY)) return true;
        if (other.id.equals(ANY)) return false;
        String namespace = idNamespace();
        if (namespace == null) return id.equals(other.id);
        String otherNamespace = other.idNamespace();
        return otherNamespace != null ? otherNamespace.equals(namespace) : inNamespace(other.id, namespace);
    }

    /**
     * True if the [kind] entry [rule] covers the entry [entry] ({@link #covers}), including an entry equal to it.
     * Entries that aren't valid patterns only cover themselves.
     */
    public static boolean covers(FilterKind kind, String rule, String entry, TagCheck tags) {
        if (rule.equals(entry)) return true;
        EntryPattern a = parse(kind, rule), b = parse(kind, entry);
        return a != null && b != null && a.covers(b, tags);
    }

    /**
     * True if the [kind] entry [entry] matches [key]. An entry that isn't a valid pattern matches the key with exactly
     * that name, from any source or none, as the compiled rules do.
     */
    public static boolean entryMatches(FilterKind kind, String entry, String key, TagCheck tags) {
        EntryPattern pattern = parse(kind, entry);
        return pattern == null ? entry.equals(key) || entry.equals(idOf(key)) : pattern.matches(key, tags);
    }

    /** The entry as saved: "id" or "id@source". */
    @Override
    public String toString() {
        return source == null ? id : id + SOURCE + source;
    }
}
