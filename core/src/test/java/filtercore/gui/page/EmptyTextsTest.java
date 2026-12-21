package filtercore.gui.page;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What the Scan and Hidden pages say while empty, with and without a filter mod installed. */
class EmptyTextsTest {

    @Test
    void withoutAFilterBothPagesSaySo() {
        // Whatever a scan did: with no scanner it could never find anything.
        assertEquals(EmptyTexts.NO_FILTER, EmptyTexts.scan(0, false, false));
        assertEquals(EmptyTexts.NO_FILTER, EmptyTexts.scan(0, true, false));
        assertEquals(EmptyTexts.NO_FILTER, EmptyTexts.scan(0, false, true));
        assertEquals(EmptyTexts.NO_FILTER, EmptyTexts.hidden(0));
    }

    @Test
    void withAFilterThePagesReadAsBefore() {
        assertEquals("empty_first", EmptyTexts.scan(1, false, false));
        assertEquals("empty_running", EmptyTexts.scan(1, true, false));
        assertEquals("empty_running", EmptyTexts.scan(2, true, true));
        assertEquals("empty_none", EmptyTexts.scan(2, false, true));
        assertEquals("filtercore.hidden.empty", EmptyTexts.hidden(1));
    }
}
