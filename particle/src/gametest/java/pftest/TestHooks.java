package pftest;

/** Switches and counts for the test mod's mixins, which can't be reached from other classes. Game's thread. */
public final class TestHooks {

    /** Makes the next particle the engine adds throw, as a broken mod's particle code would. */
    public static volatile boolean failNextAdd;
    /** How many times the movement tick reached its end: what another mod's hook there would see. */
    public static volatile long movementTicksEnded;

    private TestHooks() {}
}
