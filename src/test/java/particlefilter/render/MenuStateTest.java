package particlefilter.render;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The menu-open and typing checks the gui registers, read by code that can't know the gui's screens. */
class MenuStateTest {

    @AfterEach
    void unregister() {
        MenuState.register(() -> false, () -> false);
    }

    @Test
    void closedUntilTheGuiRegistersItsChecks() {
        assertFalse(MenuState.isOpen());
        assertFalse(MenuState.isTyping());
    }

    @Test
    void theChecksAreReadEachTime() {
        AtomicBoolean open = new AtomicBoolean(), typing = new AtomicBoolean();
        MenuState.register(open::get, typing::get);
        assertFalse(MenuState.isOpen());
        open.set(true);
        assertTrue(MenuState.isOpen());
        assertFalse(MenuState.isTyping());
        typing.set(true);
        assertTrue(MenuState.isTyping());
    }
}
