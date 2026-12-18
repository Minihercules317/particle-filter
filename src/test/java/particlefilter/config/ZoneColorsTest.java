package particlefilter.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The zone palette, and the blending that brightens and dims outlines. */
class ZoneColorsTest {

    @Test
    void thePaletteHasOneColorPerSavedIndex() {
        // Saved zones store their color as an index below COLOR_COUNT, which PfConfig.assignColors picks from.
        assertEquals(Zone.COLOR_COUNT, ZoneColors.PALETTE.length);
    }

    @Test
    void aZoneWithoutAColorIsTheFirstAndIndexesWrapAround() {
        Zone zone = new Zone();
        assertEquals(ZoneColors.PALETTE[0], ZoneColors.of(zone));
        zone.color = 2;
        assertEquals(ZoneColors.PALETTE[2], ZoneColors.of(zone));
        zone.color = Zone.COLOR_COUNT + 1;
        assertEquals(ZoneColors.PALETTE[1], ZoneColors.of(zone));
        zone.color = -1;
        assertEquals(ZoneColors.PALETTE[Zone.COLOR_COUNT - 1], ZoneColors.of(zone));
    }

    @Test
    void mixBlendsEachChannelAndKeepsWithinTheEnds() {
        assertEquals(0xFF102030, ZoneColors.mix(0xFF102030, 0x80FFFFFF, 0));
        assertEquals(0x80FFFFFF, ZoneColors.mix(0xFF102030, 0x80FFFFFF, 1));
        assertEquals(0xFF102030, ZoneColors.mix(0xFF102030, 0x80FFFFFF, -2));
        assertEquals(0x80FFFFFF, ZoneColors.mix(0xFF102030, 0x80FFFFFF, 3));
        assertEquals(0xC0808080, ZoneColors.mix(0xFF000000, 0x80FFFFFF, 0.5f)); // rounded half way
        assertEquals(0xFF808080, ZoneColors.mix(0xFFFFFFFF, 0xFF000000, 0.5f)); // halves round up either way
    }
}
