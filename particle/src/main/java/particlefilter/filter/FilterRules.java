package particlefilter.filter;

import filtercore.config.FilterMode;
import filtercore.config.Zone;
import filtercore.filter.EntryPattern.TagCheck;
import filtercore.filter.KindRules;

import java.util.List;

/**
 * The particle kind's compiled rules ({@link KindRules} for {@link ParticlePattern#KIND}), checked as particles spawn,
 * and the switches every kind shares (Hold to Show All, rebuilding).
 */
public final class FilterRules {

    private static final KindRules PARTICLES = KindRules.of(ParticlePattern.KIND);

    private FilterRules() {}

    public static boolean isShowingAll() {
        return KindRules.isShowingAll();
    }

    /** Pauses or resumes every rule; recompiles only when the state changes. */
    public static void setShowAll(boolean show) {
        KindRules.setShowAll(show);
    }

    /** Recompiles every kind's rules ({@link KindRules#rebuildAll}). */
    public static void rebuild() {
        KindRules.rebuildAll();
    }

    /** The particle rules [mode] keeps ({@link KindRules#compile}). */
    static KindRules.Snapshot compile(FilterMode mode, List<String> everywhere, List<Zone> zonesHere, TagCheck tags) {
        return KindRules.compile(ParticlePattern.KIND, mode, everywhere, zonesHere, tags);
    }

    /**
     * True if the rule [entry] covers the particle [key], as the compiled rules would (tags answered by the game). An
     * entry that isn't a valid pattern covers the particle with exactly that name, made from any block or none.
     */
    public static boolean entryMatches(String entry, String key) {
        return PARTICLES.entryMatches(entry, key);
    }

    /** Block tags as the compiled rules see them: from the game once compiled in a world. */
    public static TagCheck tags() {
        return KindRules.tags();
    }

    public static boolean hasParticleRules() {
        return PARTICLES.hasRules();
    }

    /**
     * True if [key] is hidden everywhere, or in a zone containing the point. [key] is the type id or class name
     * [base], plus the block the particle was made from if any ({@link ParticleKey}); rules for [base] cover every block.
     */
    public static boolean isParticleHidden(String base, String key, double x, double y, double z) {
        return PARTICLES.hides(base, key, x, y, z);
    }

    /**
     * True if every particle made from [blockId] is hidden everywhere (e.g. by "*@minecraft:stone" or "*@#c:ores"), so
     * breaking and mining it can skip making particles at all.
     */
    public static boolean hidesEverythingFrom(String blockId) {
        return PARTICLES.hidesEverythingFrom(blockId);
    }
}
