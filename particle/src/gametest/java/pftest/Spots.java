package pftest;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import particlefilter.scan.ParticleScan;

/** Places in the test world far enough apart to be separate sources, and scans of what spawns there. */
final class Spots {

    /** Blocks to stand on and scan from, 20 blocks apart. */
    static final BlockPos FIRST = new BlockPos(0, 99, 0);
    static final BlockPos SECOND = new BlockPos(20, 99, 0);

    /** Spawn spots above those blocks, high enough that a zone there isn't taken for one at the scanned block. */
    static final BlockPos A = FIRST.above(4);
    static final BlockPos B = SECOND.above(4);
    /** Between the two and off to the side, a source of its own. */
    static final BlockPos C = new BlockPos(10, 103, 12);

    private Spots() {}

    /** Some of a particle at a spot. */
    record Spawn(ParticleOptions particle, BlockPos at, int count) {}

    static Spawn spawn(ParticleOptions particle, BlockPos at, int count) {
        return new Spawn(particle, at, count);
    }

    /** Scans from the block the player stands on while [spawns] appear, and waits for the results. */
    static void scan(Spawn... spawns) {
        Game.run(ParticleScan::start);
        for (Spawn spawn : spawns) Game.spawn(spawn.particle, spawn.at, spawn.count);
        Game.waitFor("the scan to end", 20, () -> !ParticleScan.isRunning());
        Game.ticks(2);
    }
}
