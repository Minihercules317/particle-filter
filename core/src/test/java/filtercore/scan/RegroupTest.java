package filtercore.scan;

import filtercore.TestKinds;
import filtercore.api.FilterKind;
import filtercore.config.Zone;
import filtercore.scan.Regroup.Member;
import filtercore.scan.Regroup.Placed;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Regrouping the zones the latest scan made: what each source of each entry becomes. */
class RegroupTest {

    private static final FilterKind PARTICLE = TestKinds.PARTICLE;
    /** A second kind, whose entries can read the same as particle entries. */
    private static final FilterKind BLOCK_ENTITY = new FilterKind("block_entity", false, false);

    private static final String SMOKE = "minecraft:smoke";
    private static final String FLAME = "minecraft:flame";
    /** Three sources far apart, so they never merge. */
    private static final ZoneFit.Box A = new ZoneFit.Box(0, 0, 0, 2, 2, 2, false);
    private static final ZoneFit.Box B = new ZoneFit.Box(100, 0, 0, 2, 2, 2, false);
    private static final ZoneFit.Box C = new ZoneFit.Box(200, 0, 0, 2, 2, 2, false);
    private static final int MERGE_PERCENT = 50;

    /** A zone the latest scan made, with id [id] over [box], listing [on] switched on and [off] switched off. */
    private static Zone zone(String id, ZoneFit.Box box, List<String> on, List<String> off) {
        Zone zone = new Zone();
        zone.id = id;
        box.applyTo(zone);
        zone.set(PARTICLE, on, off);
        return zone;
    }

    /** The plan for particle entries: [added] and [sources] name them. */
    private static Regroup.Plan plan(List<Zone> managed, List<Placed> placed, Collection<String> added, Map<String, List<ZoneFit.Box>> sources) {
        return Regroup.plan(managed, placed, added.stream().map(e -> new KindEntry(PARTICLE, e)).toList(),
            e -> sources.getOrDefault(e.entry(), List.of()), MERGE_PERCENT, List.of(PARTICLE));
    }

    /** A source of the particle entry [entry] that the last regroup put in zone [zoneId]. */
    private static Placed placed(String zoneId, String entry, ZoneFit.Box box) {
        return new Placed(zoneId, new KindEntry(PARTICLE, entry), box);
    }

    /** The members for the particle entry [entry], as "on@box" or "off@box", in plan order. */
    private static List<String> of(Regroup.Plan plan, String entry) {
        return of(plan, new KindEntry(PARTICLE, entry));
    }

    private static List<String> of(Regroup.Plan plan, KindEntry entry) {
        return plan.members().stream().filter(m -> m.entry().equals(entry))
            .map(m -> (m.on() ? "on@" : "off@") + m.box().minX()).sorted().toList();
    }

    /** Smoke has sources A and B, flame has C; Here put smoke's in zones "a" and "b". */
    private static final Map<String, List<ZoneFit.Box>> SOURCES = Map.of(SMOKE, List.of(A, B), FLAME, List.of(C));
    private static final List<Placed> SMOKE_PLACED = List.of(placed("a", SMOKE, A), placed("b", SMOKE, B));

    @Test
    void sourcesOfAnEntrySwitchedOnAreEachHidden() {
        Regroup.Plan plan = plan(List.of(), List.of(), List.of(SMOKE), SOURCES);

        assertEquals(List.of("on@0", "on@100"), of(plan, SMOKE));
        assertEquals(2, plan.groups().size());
    }

    @Test
    void zoneDeletedByThePlayerStaysDeleted() {
        // Zone "b" was deleted on the Hidden or Zones page; hiding flame then regroups.
        List<Zone> managed = List.of(zone("a", A, List.of(SMOKE), List.of()));

        Regroup.Plan plan = plan(managed, SMOKE_PLACED, List.of(FLAME), SOURCES);

        assertEquals(List.of("on@0"), of(plan, SMOKE));
        assertEquals(List.of("on@200"), of(plan, FLAME));
    }

    @Test
    void zoneDeletedByThePlayerStaysDeletedAcrossRegroups() {
        // Seen in game: the deleted zone stayed gone for one regroup and came back at the next.
        List<Zone> managed = List.of(zone("a", A, List.of(SMOKE), List.of()));
        Regroup.Plan first = plan(managed, SMOKE_PLACED, List.of(FLAME), SOURCES);
        List<String> ids = first.groups().stream().map(g -> first.members().get(g.members().get(0)).entry().entry().equals(SMOKE) ? "a" : "f").toList();
        List<Zone> after = List.of(zone("a", A, List.of(SMOKE), List.of()), zone("f", C, List.of(FLAME), List.of()));

        Regroup.Plan second = plan(after, Regroup.placedAfter(first, ids), List.of(), SOURCES);

        assertEquals(List.of("on@0"), of(second, SMOKE));
        assertEquals(List.of("on@200"), of(second, FLAME));
    }

    @Test
    void switchingHereOnAgainForgetsDeletedSources() {
        List<Zone> managed = List.of(zone("a", A, List.of(SMOKE), List.of()));
        Regroup.Plan first = plan(managed, SMOKE_PLACED, List.of(SMOKE), SOURCES);
        List<String> ids = first.groups().stream().map(g -> "z" + first.members().get(g.members().get(0)).box().minX()).toList();
        List<Zone> after = List.of(zone("z0", A, List.of(SMOKE), List.of()), zone("z100", B, List.of(SMOKE), List.of()));

        Regroup.Plan second = plan(after, Regroup.placedAfter(first, ids), List.of(), SOURCES);

        assertEquals(List.of("on@0", "on@100"), of(second, SMOKE));
    }

    @Test
    void entrySwitchedOffInOneZoneStaysOffThere() {
        List<Zone> managed = List.of(zone("a", A, List.of(SMOKE), List.of()), zone("b", B, List.of(), List.of(SMOKE)));

        Regroup.Plan plan = plan(managed, SMOKE_PLACED, List.of(FLAME), SOURCES);

        assertEquals(List.of("off@100", "on@0"), of(plan, SMOKE));
    }

    @Test
    void entryDeletedFromOneZoneStaysDeletedThere() {
        List<Zone> managed = List.of(zone("a", A, List.of(SMOKE), List.of()), zone("b", B, List.of(), List.of()));

        Regroup.Plan plan = plan(managed, SMOKE_PLACED, List.of(), SOURCES);

        assertEquals(List.of("on@0"), of(plan, SMOKE));
    }

    @Test
    void zoneEditedByHandIsLeftToItself() {
        // Editing zone "b" by hand stops fitting it, so it is no longer managed; its source isn't covered twice.
        List<Zone> managed = List.of(zone("a", A, List.of(SMOKE), List.of()));

        Regroup.Plan plan = plan(managed, SMOKE_PLACED, List.of(), SOURCES);

        assertEquals(List.of("on@0"), of(plan, SMOKE));
    }

    @Test
    void switchingHereOnAgainHidesEverySource() {
        // After a deleted zone, Here switched on for smoke again brings back every source.
        List<Zone> managed = List.of(zone("a", A, List.of(SMOKE), List.of()));

        Regroup.Plan plan = plan(managed, SMOKE_PLACED, List.of(SMOKE), SOURCES);

        assertEquals(List.of("on@0", "on@100"), of(plan, SMOKE));
    }

    @Test
    void newSourceFromChangedSettingsTakesTheEntrysState() {
        // More zones per particle (or a new source distance) gives smoke a source D that no zone had yet.
        ZoneFit.Box d = new ZoneFit.Box(300, 0, 0, 2, 2, 2, false);
        List<Zone> managed = List.of(zone("a", A, List.of(), List.of(SMOKE)));

        Regroup.Plan plan = plan(managed, List.of(placed("a", SMOKE, A)), List.of(), Map.of(SMOKE, List.of(A, d)));

        assertEquals(List.of("off@0", "off@300"), of(plan, SMOKE));
    }

    @Test
    void entryWithoutSourcesKeepsEachZoneListingIt() {
        // A group rule the scan saw nothing for stays in every zone that lists it.
        String group = "create:*";
        List<Zone> managed = List.of(zone("a", A, List.of(group), List.of()), zone("b", B, List.of(), List.of(group)));

        Regroup.Plan plan = plan(managed, List.of(), List.of(), Map.of());

        assertEquals(List.of("off@100", "on@0"), of(plan, group));
    }

    @Test
    void entriesOfEachKindAreKeptApart() {
        // "create:*" is one entry for particles (on) and another for block entities (off), in the same zone.
        Zone zone = zone("a", A, List.of("create:*"), List.of());
        zone.set(BLOCK_ENTITY, List.of(), List.of("create:*"));

        Regroup.Plan plan = Regroup.plan(List.of(zone), List.of(), List.of(), e -> List.of(), MERGE_PERCENT, List.of(PARTICLE, BLOCK_ENTITY));

        assertEquals(List.of("on@0"), of(plan, new KindEntry(PARTICLE, "create:*")));
        assertEquals(List.of("off@0"), of(plan, new KindEntry(BLOCK_ENTITY, "create:*")));
    }

    @Test
    void kindsNotGivenAreLeftOut() {
        // A kind no scanner records (its module isn't installed) keeps its entries; the regroup doesn't place them.
        Zone zone = zone("a", A, List.of(SMOKE), List.of());
        zone.set(BLOCK_ENTITY, List.of("create:water_wheel"), List.of());

        Regroup.Plan plan = Regroup.plan(List.of(zone), List.of(), List.of(), e -> List.of(), MERGE_PERCENT, List.of(PARTICLE));

        assertEquals(List.of(new KindEntry(PARTICLE, SMOKE)), plan.members().stream().map(Member::entry).toList());
    }

    @Test
    void membersAreSortedLargestFirst() {
        ZoneFit.Box big = new ZoneFit.Box(500, 0, 0, 5, 5, 5, false);
        Regroup.Plan plan = plan(List.of(), List.of(), List.of(SMOKE), Map.of(SMOKE, List.of(A, big)));

        List<Member> members = plan.members();
        assertEquals(big, members.get(0).box());
    }
}
