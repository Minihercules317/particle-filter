package renderfilter;

import filtercore.api.KindMenu;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RenderKindsTest {

    @Test
    void theBoxTakesATypeOrAMod() {
        assertEquals("create:water_wheel", RenderKinds.typedBlockEntityEntry("create:water_wheel"));
        assertEquals("create:water_wheel", RenderKinds.typedBlockEntityEntry("  create:water_wheel "));
        assertEquals("create:*", RenderKinds.typedBlockEntityEntry("create:*"));
    }

    @Test
    void theBoxRefusesWhatCantBeAnEverywhereEntry() {
        // "*" (every block entity) is for zones only, and block entity entries have no source part.
        assertNull(RenderKinds.typedBlockEntityEntry("*"));
        assertNull(RenderKinds.typedBlockEntityEntry(""));
        assertNull(RenderKinds.typedBlockEntityEntry("   "));
        assertNull(RenderKinds.typedBlockEntityEntry("create:water_wheel@minecraft:stone"));
        assertNull(RenderKinds.typedBlockEntityEntry("#c:ores"));
    }

    @Test
    void onlyFrozenBlockEntitiesHaveABox() {
        // One button beside Particle Filter's two keeps the box usable at the menu's smallest width.
        KindMenu.AddBox box = RenderKinds.FROZEN_BLOCK_ENTITY_MENU.addBox();
        assertNotNull(box);
        assertEquals(1, box.buttons().size());
        assertNull(RenderKinds.BLOCK_ENTITY_MENU.addBox());
        assertNull(RenderKinds.ENTITY_MENU.addBox());
    }

    @Test
    void entitiesNeverTakeEveryType() {
        // Only block entities may hide "*" in a zone (the owner's "1B"): never every entity, so mobs can't all vanish.
        assertTrue(RenderKinds.BLOCK_ENTITY.anyInZones());
        assertTrue(RenderKinds.FROZEN_BLOCK_ENTITY.anyInZones());
        assertFalse(RenderKinds.ENTITY.anyInZones());
    }
}
