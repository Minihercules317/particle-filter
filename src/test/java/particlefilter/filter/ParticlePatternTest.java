package particlefilter.filter;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static particlefilter.filter.ParticlePattern.blockEntry;
import static particlefilter.filter.ParticlePattern.enterEntry;

/** The particle kind's entries, as the Hidden page's box and the Toggle block key make them. */
class ParticlePatternTest {

    @Test
    void blockEntryFillsInTheNamespace() {
        assertEquals("*@minecraft:stone", blockEntry("stone"));
        assertEquals("*@#minecraft:logs", blockEntry(" #logs "));
        assertEquals("*@geore:*", blockEntry("geore:*"));
    }

    @Test
    void enterHidesTheTextAsAParticleElseAsABlock() {
        // Enter in the Hidden page's box: a particle when the text reads as one, else what is made from the block.
        assertEquals("minecraft:smoke", enterEntry(" minecraft:smoke "));
        assertEquals("geore:*", enterEntry("geore:*"));
        assertEquals("minecraft:block@#c:ores", enterEntry("minecraft:block@#c:ores"));
        assertEquals("*@#c:ores", enterEntry("#c:ores"), "the box's own example");
        assertEquals("*@#minecraft:logs", enterEntry("#logs"));
        assertNull(enterEntry("   "));
        assertNull(enterEntry("not an id!"));
    }
}
