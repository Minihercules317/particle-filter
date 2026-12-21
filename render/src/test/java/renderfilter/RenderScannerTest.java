package renderfilter;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RenderScannerTest {

    @Test
    void aRowReadsAsTimeOrCount() {
        RenderScanner scanner = RenderScanner.BLOCK_ENTITIES;
        assertEquals("1.25 ms", scanner.measure(40, 1.25));
        assertEquals("0.01 ms", scanner.measure(40, 0.01));
        assertEquals("<0.01 ms", scanner.measure(40, 0.004));
        // Nothing timed (Flywheel draws them, or every one is hidden): the count instead.
        assertEquals("×40", scanner.measure(40, 0));
    }

    @Test
    void blockEntitiesFreezeByDefaultAndEntitiesOnlyHide() {
        assertEquals(RenderKinds.FROZEN_BLOCK_ENTITY, RenderScanner.BLOCK_ENTITIES.modes().get(0).kind());
        assertEquals(RenderKinds.BLOCK_ENTITY, RenderScanner.BLOCK_ENTITIES.modes().get(1).kind());
        assertEquals(0, RenderScanner.ENTITIES.modes().size());
    }
}
