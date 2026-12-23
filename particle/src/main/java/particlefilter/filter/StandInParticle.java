package particlefilter.filter;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.NoRenderParticle;

/**
 * Given in place of a hidden particle to code that sets the particle up without checking that it got one. It draws
 * nothing and is never added to the engine, so what is set on it has no effect.
 */
public final class StandInParticle extends NoRenderParticle {

    public StandInParticle(ClientLevel level) {
        super(level, 0, 0, 0);
    }
}
