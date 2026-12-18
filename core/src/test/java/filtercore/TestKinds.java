package filtercore;

import filtercore.api.FilterKind;

/**
 * Kinds for the core's tests, which don't depend on Particle Filter. The core saves the particle kind's entries in
 * 1.3.0's own fields, by its id, so the config tests use a kind with that id and Particle Filter's flags
 * ({@code ParticlePatternTest} checks the real one matches).
 */
public final class TestKinds {

    public static final FilterKind PARTICLE = new FilterKind("particle", true, true);

    private TestKinds() {}
}
