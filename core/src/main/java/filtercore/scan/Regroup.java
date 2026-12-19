package filtercore.scan;

import filtercore.api.FilterKind;
import filtercore.config.Zone;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * How {@link FittedZones} regroups the zones the latest scan made: which source of which entry goes in which zone. Only
 * plain inputs (zones, source boxes), so it runs without the game and is unit tested. Entries carry their kind
 * ({@link KindEntry}): a zone lists entries of every kind, and a regroup keeps those of the kinds it was given.
 *
 * Each source of an entry keeps what the player left it as in the zone the last regroup put it in: switched on, switched
 * off, or gone, when the player deleted the entry from that zone or the zone itself, or edited the zone by hand (which
 * leaves it to itself). Only switching Here on for the entry again brings every source back.
 */
final class Regroup {

    private Regroup() {}

    /** One source of an entry in a zone the latest scan made; [on] is false while switched off. */
    record Member(KindEntry entry, boolean on, ZoneFit.Box box) {}

    /** A source of [entry], [box], that the last regroup put in the zone [zoneId]. */
    record Placed(String zoneId, KindEntry entry, ZoneFit.Box box) {}

    /**
     * The [members] and the groups {@link ZoneFit#merge} makes of them, one zone each, for the zones [managed]; [removed]
     * are the sources the player took out, remembered so later regroups leave them out too.
     */
    record Plan(List<Zone> managed, List<Member> members, List<ZoneFit.Merged> groups, List<Placed> removed) {}

    /**
     * The sources placed after applying [plan], with [zoneIds] the id of the zone each of its groups went to, plus the
     * ones the player removed (with no zone): what the next {@link #plan} reads back.
     */
    static List<Placed> placedAfter(Plan plan, List<String> zoneIds) {
        List<Placed> placed = new ArrayList<>();
        for (int g = 0; g < plan.groups().size(); g++) {
            for (int i : plan.groups().get(g).members()) {
                Member m = plan.members().get(i);
                placed.add(new Placed(zoneIds.get(g), m.entry(), m.box()));
            }
        }
        placed.addAll(plan.removed());
        return List.copyOf(placed);
    }

    /** What became of a placed source: still in its zone, on or off, or gone from it. */
    private enum State { ON, OFF, GONE }

    private record Known(ZoneFit.Box box, State state) {}

    /**
     * How the zones [managed] would be grouped with [added] switched on: a member per source of each entry of the
     * [kinds], from [sources], in the state the player left it in ([placed] says which zone each source was put in),
     * and the groups {@link ZoneFit#merge} makes of them at [mergePercent]. An entry in [added] is on at every source.
     * An entry the scan has no source for stays in each managed zone listing it, with that zone's box.
     */
    static Plan plan(List<Zone> managed, List<Placed> placed, Collection<KindEntry> added, Function<KindEntry, List<ZoneFit.Box>> sources,
                     int mergePercent, Collection<FilterKind> kinds) {
        Map<String, Zone> byId = new HashMap<>();
        for (Zone zone : managed) byId.put(zone.id, zone);
        Map<KindEntry, List<Known>> known = new HashMap<>();
        List<Placed> removed = new ArrayList<>();
        for (Placed p : placed) {
            State state = stateIn(p.zoneId() == null ? null : byId.get(p.zoneId()), p.entry());
            known.computeIfAbsent(p.entry(), e -> new ArrayList<>()).add(new Known(p.box(), state));
            // Switching Here on for the entry again forgets what was removed.
            if (state == State.GONE && !added.contains(p.entry())) removed.add(new Placed(null, p.entry(), p.box()));
        }

        Set<KindEntry> entries = new LinkedHashSet<>();
        for (Zone zone : managed) {
            for (FilterKind kind : kinds) {
                for (String entry : zone.on(kind)) entries.add(new KindEntry(kind, entry));
                for (String entry : zone.off(kind)) entries.add(new KindEntry(kind, entry));
            }
        }
        entries.addAll(added);

        List<Member> members = new ArrayList<>();
        for (KindEntry entry : entries) {
            List<ZoneFit.Box> own = sources.apply(entry);
            if (own.isEmpty()) {
                for (Zone zone : managed) {
                    State state = stateIn(zone, entry);
                    if (state != State.GONE) members.add(new Member(entry, state == State.ON, ZoneFit.Box.of(zone)));
                }
                continue;
            }
            boolean fresh = added.contains(entry);
            List<Known> past = known.getOrDefault(entry, List.of());
            for (ZoneFit.Box box : own) {
                State state = fresh ? State.ON : stateAt(box, past, entry, managed);
                if (state != State.GONE) members.add(new Member(entry, state == State.ON, box));
            }
        }
        members.sort(Comparator.comparingLong((Member m) -> m.box().volume()).reversed());
        List<ZoneFit.Merged> merged = ZoneFit.merge(members.stream().map(Member::box).toList(), mergePercent);
        return new Plan(managed, members, merged, List.copyOf(removed));
    }

    /** [entry] in [zone]: on, off, or gone (not listed, or no zone: deleted or no longer managed). */
    private static State stateIn(Zone zone, KindEntry entry) {
        if (zone == null) return State.GONE;
        if (zone.on(entry.kind()).contains(entry.entry())) return State.ON;
        if (zone.off(entry.kind()).contains(entry.entry())) return State.OFF;
        return State.GONE;
    }

    /**
     * The state for [entry]'s source [box]: that of the placed sources it overlaps (on if any is on, else off if any is
     * off, else gone). A source none overlaps, new since settings changed, takes the entry's state in the zones: on if
     * on in any, else off.
     */
    private static State stateAt(ZoneFit.Box box, List<Known> past, KindEntry entry, List<Zone> managed) {
        boolean overlapped = false;
        boolean off = false;
        for (Known k : past) {
            if (!k.box().aabb().intersects(box.aabb())) continue;
            overlapped = true;
            if (k.state() == State.ON) return State.ON;
            off |= k.state() == State.OFF;
        }
        if (off) return State.OFF;
        if (overlapped) return State.GONE;
        State any = State.GONE;
        for (Known k : past) {
            if (k.state() == State.ON) return State.ON;
            if (k.state() == State.OFF) any = State.OFF;
        }
        if (any != State.GONE || !past.isEmpty()) return any;
        // Nothing placed yet for this entry (e.g. listed in a zone before tracking began): read the zones.
        for (Zone zone : managed) {
            State state = stateIn(zone, entry);
            if (state == State.ON) return State.ON;
            if (state == State.OFF) any = State.OFF;
        }
        return any;
    }
}
