package particlefilter.gui;

import org.junit.jupiter.api.Test;
import particlefilter.api.FilterKind;
import particlefilter.api.KindMenu;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Lists of entries grouped by kind. */
class KindGroupsTest {

    private record Menu(FilterKind kind) implements KindMenu {
        @Override
        public String nameKey() {
            return "kind." + kind.id();
        }

        @Override
        public String entryName(String entry) {
            return entry;
        }

        @Override
        public int entryColor(String entry) {
            return 0;
        }
    }

    private static final KindMenu PARTICLES = new Menu(new FilterKind("particle", true, true));
    private static final KindMenu PLAIN = new Menu(new FilterKind("plain", false, false));

    @Test
    void kindsWithEntriesAreGroupedInTheKindsOrderOnBeforeOff() {
        Map<String, List<String>> on = Map.of("particle", List.of("minecraft:smoke"), "plain", List.of("create:belt"));
        Map<String, List<String>> off = Map.of("particle", List.of("minecraft:flame", "minecraft:smoke"), "plain", List.of());

        List<KindGroups.Group> groups = KindGroups.of(List.of(PLAIN, PARTICLES), k -> on.get(k.id()), k -> off.get(k.id()));

        assertEquals(List.of(PLAIN, PARTICLES), groups.stream().map(KindGroups.Group::menu).toList());
        assertEquals(List.of("minecraft:smoke", "minecraft:flame"), groups.get(1).entries());
        assertEquals(3, KindGroups.count(groups));
        assertEquals(2, KindGroups.onCount(List.of(PLAIN, PARTICLES), k -> on.get(k.id())));
    }

    @Test
    void kindWithoutEntriesHasNoGroup() {
        List<KindGroups.Group> groups = KindGroups.of(List.of(PARTICLES, PLAIN),
            k -> k == PLAIN.kind() ? List.of() : List.of("minecraft:smoke"), k -> List.of());

        assertEquals(List.of(PARTICLES), groups.stream().map(KindGroups.Group::menu).toList());
    }

    @Test
    void kindsAreNamedOnlyWhenThereIsMoreThanOne() {
        assertFalse(KindGroups.showNames(List.of(PARTICLES)), "a list looks as it did before kinds");
        assertTrue(KindGroups.showNames(List.of(PARTICLES, PLAIN)));
    }
}
