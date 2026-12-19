package filtercore.api;

import filtercore.api.FilterKind;
import filtercore.config.FilterMode;
import filtercore.config.Zone;
import filtercore.filter.KindRules;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A kind's compiled rules looked up ahead against every id it has, as Render Filter does with registry types. */
class ResolvedRulesTest {

    private static final FilterKind PLAIN = new FilterKind("plain", false, false);

    /** Stand-ins for registry entries, by id. */
    private enum Type { WHEEL, LARGE_WHEEL, CABLE, CHEST }

    private static final Map<String, Type> TYPES = new LinkedHashMap<>();
    static {
        TYPES.put("create:water_wheel", Type.WHEEL);
        TYPES.put("create:large_water_wheel", Type.LARGE_WHEEL);
        TYPES.put("mekanism:universal_cable", Type.CABLE);
        TYPES.put("minecraft:chest", Type.CHEST);
    }

    /** A zone over blocks [0, 4) on every axis, hiding [on] and listing [off] switched off. */
    private static Zone zone(List<String> on, List<String> off) {
        Zone zone = new Zone();
        zone.setBox(0, 0, 0, 4, 4, 4);
        zone.set(PLAIN, on, off);
        return zone;
    }

    private static ResolvedRules<Type> resolve(FilterMode mode, List<String> everywhere, List<Zone> zones) {
        return KindRules.compile(PLAIN, mode, everywhere, zones, EntryPattern.TagCheck.NONE).resolve(TYPES);
    }

    @Test
    void everywhereEntriesHideTheirTypesAnywhere() {
        ResolvedRules<Type> rules = resolve(FilterMode.ALL, List.of("create:*"), List.of());

        assertEquals(Set.of(Type.WHEEL, Type.LARGE_WHEEL), rules.everywhere());
        assertTrue(rules.hides(Type.WHEEL, 1000, 64, -1000));
        assertFalse(rules.hides(Type.CHEST, 1000, 64, -1000));
        assertTrue(rules.zones().isEmpty());
    }

    @Test
    void zoneEntriesHideOnlyInsideTheZone() {
        ResolvedRules<Type> rules = resolve(FilterMode.ALL, List.of(), List.of(zone(List.of("mekanism:universal_cable"), List.of("minecraft:chest"))));

        assertTrue(rules.hides(Type.CABLE, 1.5, 1.5, 1.5));
        assertFalse(rules.hides(Type.CABLE, 4.5, 1.5, 1.5), "the box ends at 4");
        assertFalse(rules.hides(Type.CHEST, 1.5, 1.5, 1.5), "switched off");
        assertEquals(Set.of(Type.CABLE), rules.zones().get(0).hidden());
        assertTrue(rules.inZone(0, 0, 0));
        assertFalse(rules.inZone(-0.01, 0, 0));
    }

    @Test
    void anywhereIsEverythingSomeRuleHides() {
        ResolvedRules<Type> rules = resolve(FilterMode.ALL, List.of("minecraft:chest"), List.of(zone(List.of("create:water_wheel"), List.of())));

        assertEquals(Set.of(Type.CHEST, Type.WHEEL), rules.anywhere());
        assertFalse(rules.isEmpty());
    }

    @Test
    void activeRulesLeavesOutWhatItSwitchesOff() {
        List<Zone> zones = List.of(zone(List.of("create:water_wheel"), List.of()));

        ResolvedRules<Type> zonesOnly = resolve(FilterMode.ZONES, List.of("minecraft:chest"), zones);
        ResolvedRules<Type> none = resolve(FilterMode.NONE, List.of("minecraft:chest"), zones);

        assertFalse(zonesOnly.hides(Type.CHEST, 1, 1, 1));
        assertTrue(zonesOnly.hides(Type.WHEEL, 1, 1, 1));
        assertTrue(none.isEmpty());
        assertFalse(none.hides(Type.WHEEL, 1, 1, 1));
    }

    @Test
    void zonesWithNothingResolvedAreLeftOut() {
        ResolvedRules<Type> rules = resolve(FilterMode.ALL, List.of(), List.of(zone(List.of("othermod:thing"), List.of())));

        assertTrue(rules.zones().isEmpty(), "no type of this game matches");
        assertTrue(rules.isEmpty());
        assertFalse(rules.inZone(1, 1, 1));
    }
}
