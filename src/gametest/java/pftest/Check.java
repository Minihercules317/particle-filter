package pftest;

import java.util.Objects;

/** The tests' assertions. */
final class Check {

    private Check() {}

    static void that(String what, boolean holds) {
        if (!holds) throw new AssertionError(what);
    }

    static void equal(String what, Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) throw new AssertionError(what + ": expected " + expected + " but was " + actual);
    }
}
