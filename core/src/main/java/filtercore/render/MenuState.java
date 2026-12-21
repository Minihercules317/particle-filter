package filtercore.render;

import java.util.function.BooleanSupplier;

/**
 * Whether one of the core's menu screens is open, and whether the player is typing in it. The gui registers both checks at
 * start ({@code BaseScreen.registerMenuState}), so the outlines, walking in the menu and saving can ask without knowing
 * the gui's screens. Read each frame or tick; both are false until registered.
 */
public final class MenuState {

    private static volatile BooleanSupplier open = () -> false;
    private static volatile BooleanSupplier typing = () -> false;

    private MenuState() {}

    /** Sets how to tell that a menu is open, and that a box in it is being typed in. */
    public static void register(BooleanSupplier isOpen, BooleanSupplier isTyping) {
        open = isOpen;
        typing = isTyping;
    }

    public static boolean isOpen() {
        return open.getAsBoolean();
    }

    /** True while a box in an open menu has the keyboard, so keys are letters. */
    public static boolean isTyping() {
        return typing.getAsBoolean();
    }
}
