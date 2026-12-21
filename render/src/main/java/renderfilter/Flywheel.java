package renderfilter;

import net.minecraft.world.level.Level;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.fml.ModList;

/**
 * Flywheel is optional: Create brings it, but a player without Create shouldn't need it. Everything that touches
 * Flywheel's classes lives in {@link FlywheelHook}, which the JVM loads only when one of these calls it, and these call
 * it only when Flywheel is installed. Without Flywheel nothing is drawn by it, so there is nothing to wrap or count.
 */
final class Flywheel {

    /** True if Flywheel is installed (on its own or inside Create). */
    static final boolean PRESENT = ModList.get().isLoaded("flywheel");

    private Flywheel() {}

    /** Wraps the visualizers of the listed types that have one; how many were wrapped now. */
    static int wrap(RenderRules rules) {
        return PRESENT ? FlywheelHook.wrap(rules) : 0;
    }

    /** Rebuilds the visuals whose hidden state changed; how many. */
    static int refresh(RenderRules rules) {
        return PRESENT ? FlywheelHook.refresh(rules) : 0;
    }

    /** True if Flywheel draws [level]'s visualized objects (its backend is on). */
    static boolean drawing(Level level) {
        return PRESENT && level != null && FlywheelHook.drawing(level);
    }

    /** True if Flywheel can draw objects of [type] (it has a visualizer for it). */
    static boolean visualized(BlockEntityType<?> type) {
        return PRESENT && FlywheelHook.visualized(type);
    }

    static boolean visualized(EntityType<?> type) {
        return PRESENT && FlywheelHook.visualized(type);
    }

    /** How many block entities, entities, or objects of [type] have the empty visual. */
    static int hiddenVisuals() {
        return PRESENT ? FlywheelHook.hiddenVisuals() : 0;
    }

    static int hiddenEntityVisuals() {
        return PRESENT ? FlywheelHook.hiddenEntityVisuals() : 0;
    }

    static int hiddenVisuals(Object type) {
        return PRESENT ? FlywheelHook.hiddenVisuals(type) : 0;
    }

    /** Flywheel's backend's id, for the profiler's report; "not installed" without Flywheel. */
    static String backend() {
        return PRESENT ? FlywheelHook.backend() : "not installed";
    }
}
