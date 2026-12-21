package particlefilter.filter;

/**
 * What the particle engine is in the middle of, for the particles it adds meanwhile: creating a typed particle (so
 * its add isn't filtered or counted a second time), or breaking or mining a block (so the particles it adds are named
 * with that block). The engine hook sets each when the call starts and clears it when the call returns; a call that
 * throws (a mod's particle code failing while a server message is handled, which disconnects instead of crashing)
 * never returns, so {@link #reset} clears both every tick and a stale value lasts at most the rest of that tick.
 *
 * <p>Per thread, like the calls: mods may spawn particles off the game's thread. Only the game's thread is reset.
 */
public final class SpawnContext {

    private static final ThreadLocal<Boolean> IN_TYPED_SPAWN = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static final ThreadLocal<String> BREAKING_BLOCK = new ThreadLocal<>();

    private SpawnContext() {}

    public static void startTyped() {
        IN_TYPED_SPAWN.set(Boolean.TRUE);
    }

    public static void endTyped() {
        IN_TYPED_SPAWN.set(Boolean.FALSE);
    }

    /** True while a typed particle is being created on this thread. */
    public static boolean inTyped() {
        return IN_TYPED_SPAWN.get();
    }

    public static void startBreaking(String block) {
        BREAKING_BLOCK.set(block);
    }

    public static void endBreaking() {
        BREAKING_BLOCK.remove();
    }

    /** Id of the block being broken or mined on this thread, or null. */
    public static String breakingBlock() {
        return BREAKING_BLOCK.get();
    }

    /** Every tick, on the game's thread: forgets what a call that threw left behind. */
    public static void reset() {
        IN_TYPED_SPAWN.set(Boolean.FALSE);
        BREAKING_BLOCK.remove();
    }
}
