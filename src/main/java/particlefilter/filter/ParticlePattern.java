package particlefilter.filter;

import filtercore.api.FilterKind;
import filtercore.filter.EntryPattern;
import filtercore.filter.EntryPattern.TagCheck;

/**
 * The particle kind and its entries: {@link EntryPattern}s whose id is a particle type id or, for particles created
 * without a type, a class name, and whose source is the block a particle was made from ({@link ParticleKey}).
 */
public final class ParticlePattern {

    /** Particles: entries may name a block after "@", and ids may be class names. */
    public static final FilterKind KIND = new FilterKind("particle", true, true);

    private ParticlePattern() {}

    /** [entry] as a particle pattern, with namespaces filled in, or null if it isn't a valid entry. */
    public static EntryPattern parse(String entry) {
        return EntryPattern.parse(KIND, entry);
    }

    /** True if the particle entry [rule] covers [entry] ({@link EntryPattern#covers(FilterKind, String, String, TagCheck)}). */
    public static boolean covers(String rule, String entry, TagCheck tags) {
        return EntryPattern.covers(KIND, rule, entry, tags);
    }

    /** True if the particle entry [entry] matches the particle [key] ({@link EntryPattern#entryMatches}). */
    public static boolean entryMatches(String entry, String key, TagCheck tags) {
        return EntryPattern.entryMatches(KIND, entry, key, tags);
    }

    /**
     * The entry hiding every particle made from [block]: a block id, "mod:*" or "#tag" ("*@minecraft:stone"). Blocks
     * that aren't valid are kept as written after "*@", so they stay listed and can be fixed or deleted.
     */
    public static String blockEntry(String block) {
        return EntryPattern.everythingFrom(block);
    }

    /**
     * The entry that [text], typed in the Hidden page's box, hides as a particle or, with [block], as a block; null if
     * it isn't valid.
     */
    public static String typedEntry(String text, boolean block) {
        String typed = text.trim();
        if (typed.isEmpty()) return null;
        EntryPattern pattern = parse(block ? blockEntry(typed) : typed);
        return pattern == null ? null : pattern.toString();
    }

    /**
     * The entry Enter in the Hidden page's box hides: [text] as a particle if it reads as one, else as a block (so
     * "#c:ores" hides everything made from those blocks); null if it is neither.
     */
    public static String enterEntry(String text) {
        String particle = typedEntry(text, false);
        return particle != null ? particle : typedEntry(text, true);
    }
}
