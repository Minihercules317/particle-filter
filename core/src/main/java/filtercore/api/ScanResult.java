package filtercore.api;

import filtercore.api.FilterKind;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;

import java.util.Map;

/**
 * One thing a scan saw, by [key] of its [kind]: how many it saw and how many of those the rules hid, how much it
 * weighs in the results' order and bars ([weight]: a particle's count, a type's render time), the box they fill, how
 * close the nearest came, how many were seen in each block ([spawnBlocks]) and how many showed in each ([appeared]).
 * Block maps hold at most {@link #MAX_BLOCKS} blocks.
 */
public record ScanResult(FilterKind kind, String key, int count, int hiddenCount, double weight, AABB spawns, double nearest,
                         Map<BlockPos, Integer> spawnBlocks, Map<BlockPos, Integer> appeared) {

    /** The most blocks a result's block maps hold; a scanner stops adding new blocks there. */
    public static final int MAX_BLOCKS = 1024;

    /** True if the rules hid every one it saw. */
    public boolean allHidden() {
        return hiddenCount == count;
    }
}
