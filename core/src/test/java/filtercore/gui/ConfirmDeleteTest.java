package filtercore.gui;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ConfirmDeleteTest {

    private final ConfirmDelete<String> confirm = new ConfirmDelete<>();
    private final List<String> deleted = new ArrayList<>();

    private boolean press(String target) {
        return confirm.press(target, () -> deleted.add(target));
    }

    @Test
    void theFirstPressArmsAndTheSecondDeletes() {
        assertFalse(press("a"));
        assertTrue(confirm.isArmed("a"));
        assertEquals(List.of(), deleted);
        assertTrue(press("a"));
        assertEquals(List.of("a"), deleted);
        assertFalse(confirm.isArmed("a"), "nothing stays armed after deleting");
    }

    @Test
    void pressingAnotherTargetArmsThatOneInstead() {
        press("a");
        assertFalse(press("b"));
        assertFalse(confirm.isArmed("a"));
        assertTrue(confirm.isArmed("b"));
        assertEquals(List.of(), deleted);
    }

    @Test
    void anEqualButDifferentTargetIsNotArmed() {
        String a = new String("zone");
        press(a);
        assertFalse(confirm.isArmed(new String("zone")), "zones are told apart by identity, as the pages did");
    }

    @Test
    void resetDisarms() {
        press("a");
        confirm.reset();
        assertFalse(confirm.isArmed("a"));
        assertFalse(press("a"), "after a reset the next press only arms again");
        assertEquals(List.of(), deleted);
    }
}
