package particlefilter.gui;

import filtercore.gui.Theme;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** How particle entries show in the menu's lists. */
class ParticleKindMenuTest {

    @Test
    void entryDotsAreColoredByWhatTheEntryHides() {
        assertEquals(Theme.TYPED, ParticleKindMenu.color("minecraft:smoke"));
        assertEquals(Theme.TYPED, ParticleKindMenu.color("geore:*"));
        assertEquals(Theme.UNTYPED, ParticleKindMenu.color("net.minecraft.client.particle.TerrainParticle"));
        assertEquals(Theme.UNTYPED, ParticleKindMenu.color("net.minecraft.client.particle.TerrainParticle@minecraft:stone"));
        assertEquals(Theme.BLOCK, ParticleKindMenu.color("*@minecraft:stone"));
        assertEquals(Theme.BLOCK, ParticleKindMenu.color("*@#c:ores"));
    }
}
