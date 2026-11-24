package particlefilter.gui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Theme's color choices, shared by every list that shows rule entries. */
class ThemeTest {

    @Test
    void entryDotsAreColoredByWhatTheEntryHides() {
        assertEquals(Theme.TYPED, Theme.entryColor("minecraft:smoke"));
        assertEquals(Theme.TYPED, Theme.entryColor("geore:*"));
        assertEquals(Theme.UNTYPED, Theme.entryColor("net.minecraft.client.particle.TerrainParticle"));
        assertEquals(Theme.UNTYPED, Theme.entryColor("net.minecraft.client.particle.TerrainParticle@minecraft:stone"));
        assertEquals(Theme.BLOCK, Theme.entryColor("*@minecraft:stone"));
        assertEquals(Theme.BLOCK, Theme.entryColor("*@#c:ores"));
    }
}
