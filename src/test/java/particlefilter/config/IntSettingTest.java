package particlefilter.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class IntSettingTest {

    private static final IntSetting SETTING = new IntSetting(1, 60, 3);

    @Test
    void valuesArePutInRange() {
        assertEquals(1, SETTING.clamp(0));
        assertEquals(60, SETTING.clamp(999));
        assertEquals(10, SETTING.clamp(10));
    }

    @Test
    void missingValueIsTheDefault() {
        assertEquals(3, SETTING.read(null));
        assertEquals(60, SETTING.read(61));
    }

    @Test
    void defaultMustBeInRange() {
        assertThrows(IllegalArgumentException.class, () -> new IntSetting(5, 1, 3));
        assertThrows(IllegalArgumentException.class, () -> new IntSetting(1, 5, 9));
    }
}
