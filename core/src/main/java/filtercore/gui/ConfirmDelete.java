package filtercore.gui;

/**
 * A Delete button that takes a second press: the first press on a target's button arms it (the button then asks to
 * confirm), a second press on the same target deletes. Pressing another target's button arms that one instead.
 * Screens call {@link #reset} when they are shown again, so a button never opens armed.
 */
public final class ConfirmDelete<T> {

    private T armed;

    /** True while [target]'s Delete button waits for its second press. */
    public boolean isArmed(T target) {
        return armed != null && armed == target;
    }

    /** A press on [target]'s Delete button: runs [delete] and returns true if it was armed, else arms it and returns false. */
    public boolean press(T target, Runnable delete) {
        if (isArmed(target)) {
            armed = null;
            delete.run();
            return true;
        }
        armed = target;
        return false;
    }

    /** Disarms every button. */
    public void reset() {
        armed = null;
    }
}
