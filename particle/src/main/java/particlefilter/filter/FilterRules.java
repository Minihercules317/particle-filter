package particlefilter.filter;

import filtercore.api.Rules;

/** The particle kind's compiled rules ({@link Rules} for {@link ParticlePattern#KIND}), checked as particles spawn. */
public final class FilterRules {

    private static final Rules PARTICLES = Rules.of(ParticlePattern.KIND);

    private FilterRules() {}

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
