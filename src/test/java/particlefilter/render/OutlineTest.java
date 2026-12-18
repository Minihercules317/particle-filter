package particlefilter.render;

import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;
import particlefilter.config.Zone;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The one value the menu sets each frame for what the world outlines stand out. */
class OutlineTest {

    private static Zone zone(String name) {
        Zone zone = new Zone();
        zone.name = name;
        return zone;
    }

    @Test
    void noneHasNothingToStandOut() {
        assertEquals(Set.of(), Outline.NONE.focus());
        assertEquals(List.of(), Outline.NONE.previews());
    }

    @Test
    void theFocusIsTheHighlightedZoneAndTheMore() {
        Zone a = zone("a"), b = zone("b"), c = zone("c");
        Outline outline = Outline.NONE.withHighlighted(a).withHighlightedMore(List.of(b, c));
        assertEquals(Set.of(a, b, c), outline.focus());
        // A later highlight takes the single slot; the more stay.
        assertEquals(Set.of(b, c), outline.withHighlighted(b).focus());
        assertEquals(Set.of(b, c), outline.withHighlighted(null).focus());
    }

    @Test
    void thePreviewsAreThePreviewBoxFirstThenTheMore() {
        AABB one = new AABB(0, 0, 0, 1, 1, 1), two = new AABB(2, 2, 2, 3, 3, 3), three = new AABB(4, 4, 4, 5, 5, 5);
        Outline outline = Outline.NONE.withPreviewMore(List.of(two, three)).withPreview(one);
        assertEquals(List.of(one, two, three), outline.previews());
        assertEquals(List.of(two, three), outline.withPreview(null).previews());
    }

    @Test
    void changingOneSlotKeepsTheOthers() {
        Zone a = zone("a");
        AABB box = new AABB(0, 0, 0, 1, 1, 1);
        Outline outline = Outline.NONE.withHighlighted(a).withPreview(box).withHighlightedMore(List.of()).withPreviewMore(List.of());
        assertEquals(new Outline(a, List.of(), box, List.of()), outline);
    }
}
