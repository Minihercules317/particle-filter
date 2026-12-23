package pftest;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.TerrainParticle;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
//? if neoforge {
import net.neoforged.neoforge.client.extensions.common.IClientBlockExtensions;
//?} else {
/*import net.minecraftforge.client.extensions.common.IClientBlockExtensions;
*///?}

/** Switches and counts for the test mod's mixins, which can't be reached from other classes. Game's thread. */
public final class TestHooks {

    /** Makes the next particle the engine adds throw, as a broken mod's particle code would. */
    public static volatile boolean failNextAdd;
    /** Skips every particle call that makes, breaks or mines, as a mod that hides particles by itself would. */
    public static volatile boolean skipCalls;
    /** How many times the movement tick reached its end: what another mod's hook there would see. */
    public static volatile long movementTicksEnded;

    /** A block whose mining particles {@link #OWN_HIT_EFFECTS} draws, as mods do for blocks that copy another's look. */
    static final Block OWN_EFFECTS_BLOCK = Blocks.SPONGE;

    static final IClientBlockExtensions OWN_HIT_EFFECTS = new IClientBlockExtensions() {
        @Override
        public boolean addHitEffects(BlockState state, Level level, HitResult target, ParticleEngine engine) {
            var at = target.getLocation();
            engine.add(new TerrainParticle((ClientLevel) level, at.x, at.y, at.z, 0, 0, 0, state));
            return true; // drawn here, so the loader doesn't call crack
        }
    };

    private TestHooks() {}
}
