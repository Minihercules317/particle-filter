package filtercore.scan;

import filtercore.api.ScanResult;
import filtercore.api.FilterKind;
import filtercore.config.CoreConfig;
import filtercore.config.Zone;
import filtercore.api.EntryPattern;
import filtercore.filter.KindRules;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The zones Here makes when it isn't set to an existing zone: one per source of an entry ({@link KindEntry}: a
 * particle, a block entity type, a group of them...). A source is a group of spots where what the entry covers needs
 * hiding ({@link #blocksToHide}) at most
 * {@link CoreConfig#sourceDistance()} blocks apart ({@link ZoneFit#sources}); an entry gets zones for its busiest
 * {@link CoreConfig#maxZones()} sources, leaving out those another zone listing it already covers. Boxes overlapping by at least {@link CoreConfig#mergePercent()}
 * of the smaller one merge into one zone around both ({@link ZoneFit#merge}).
 *
 * The zones the latest scan made are regrouped whenever an entry is switched on or off or a setting changes, until the
 * player edits one by hand or starts a new scan. A regroup keeps what the player did to each zone: an entry switched off
 * or deleted in one, or a zone deleted, stays so ({@link Regroup}). Any zone, whichever scan or player made it, counts as
 * hiding a key here when it lists an entry for it and contains or touches a block where the scan saw it; the key's
 * switch is on once such zones cover each source Here would make a zone for, and partly on before that. Zones hold
 * entries of every kind, so one zone may hide a particle and a block entity at the same machine.
 */
public final class FittedZones {

    /** The blocks an entry's sources were last worked out from, and the result, to reuse while neither changes. */
    private record Grouped(Map<BlockPos, Integer> blocks, int distance, List<ZoneFit.Source> sources) {}

    private static final Map<KindEntry, Grouped> grouped = new HashMap<>();
    /** {@link #blocksToHide} per entry, until a rule or zone changes. */
    private static final Map<KindEntry, Map<BlockPos, Integer>> blocksCache = new HashMap<>();
    private static int blocksStamp;
    /**
     * The blocks each entry's zones were fitted to when Here was switched on for it. Regroups keep to these: a spot that
     * shows the particle again because the player deleted a rule elsewhere must not get a zone by itself.
     */
    private static final Map<KindEntry, Map<BlockPos, Integer>> fittedTo = new HashMap<>();
    /** Zones the latest scan made and still resizes and regroups. */
    private static final Set<String> managedIds = new LinkedHashSet<>();
    /** Which zone the last regroup put each source of each entry in, so the next keeps what the player did to it. */
    private static List<Regroup.Placed> placed = List.of();
    private static boolean capped;

    private static final Map<List<KindEntry>, List<ZoneFit.Box>> hereBoxesCache = new HashMap<>();
    private static int hereBoxesStamp;

    private FittedZones() {}

    /** Called when a scan starts or the results are forgotten: zones made so far keep their entries but no longer adjust. */
    static void reset() {
        grouped.clear();
        blocksCache.clear();
        fittedTo.clear();
        managedIds.clear();
        placed = List.of();
        hereBoxesCache.clear();
        capped = false;
    }

    /** Called when a scan finishes, so sources are worked out from its results. */
    static void resultsChanged() {
        grouped.clear();
        blocksCache.clear();
        hereBoxesCache.clear();
    }

    /** True if a zone the latest scan made would have been larger than the size limit, so it misses some spawn points. */
    public static boolean anyCapped() {
        return capped;
    }

    /**
     * Where what [entry] covers needs hiding, with how many were seen in each block: where they showed, and where rules
     * hid them during the scan but none does now, such as a zone their entry was deleted from since. For a key that is
     * hidden everywhere it was seen, all of those blocks. The latest scan's zones don't count as hiding anything: these
     * are the blocks they are fitted to.
     */
    private static Map<BlockPos, Integer> blocksToHide(KindEntry entry) {
        int stamp = Objects.hash(CoreConfig.revision(), Scan.generation(), managedIds);
        if (stamp != blocksStamp) {
            blocksCache.clear();
            blocksStamp = stamp;
        }
        return blocksCache.computeIfAbsent(entry, e -> {
            Map<BlockPos, Integer> blocks = new HashMap<>();
            for (ScanResult r : Scan.resultsFor(e)) {
                blocksToHide(r, e.kind()).forEach((pos, n) -> blocks.merge(pos, n, Integer::sum));
            }
            return Map.copyOf(blocks);
        });
    }

    /** The same for one result, whose rules are entries of [kind] (its own, or one of its modes'). */
    private static Map<BlockPos, Integer> blocksToHide(ScanResult r, FilterKind kind) {
        Map<BlockPos, Integer> blocks = new HashMap<>(r.appeared());
        KindRules rules = KindRules.of(kind);
        if (CoreConfig.hiddenEverywhere(kind).stream().noneMatch(e -> rules.entryMatches(e, r.key()))) {
            List<Zone> hiding = CoreConfig.zonesHere().stream().filter(z -> !managedIds.contains(z.id)
                && z.on(kind).stream().anyMatch(e -> rules.entryMatches(e, r.key()))).toList();
            r.spawnBlocks().forEach((pos, n) -> {
                if (hiding.stream().noneMatch(z -> z.contains(pos))) blocks.putIfAbsent(pos, n);
            });
        }
        return blocks.isEmpty() ? r.spawnBlocks() : blocks;
    }

    /** [blocks], where [entry] needs hiding, as sources at the current distance, busiest first. */
    private static List<ZoneFit.Source> sources(KindEntry entry, Map<BlockPos, Integer> blocks) {
        if (blocks.isEmpty()) return List.of();
        int distance = ScanSettings.sourceDistance();
        Grouped last = grouped.get(entry);
        if (last == null || last.distance != distance || !last.blocks.equals(blocks)) {
            last = new Grouped(blocks, distance, List.copyOf(ZoneFit.sources(blocks, distance)));
            grouped.put(entry, last);
        }
        return last.sources;
    }

    /** Every source of what [entry] covers at the current distance, busiest first; empty if the scan saw none. */
    public static List<ZoneFit.Source> sourcesOf(KindEntry entry) {
        return sources(entry, blocksToHide(entry));
    }

    private static List<ZoneFit.Source> busiest(List<ZoneFit.Source> sources) {
        int most = ScanSettings.maxZones();
        return sources.size() > most ? sources.subList(0, most) : sources;
    }

    /** The [sources] no zone listing [entry] covers yet, leaving the latest scan's zones out, as they are fitted to them. */
    private static List<ZoneFit.Source> uncovered(KindEntry entry, List<ZoneFit.Source> sources) {
        List<Zone> others = CoreConfig.zonesHere().stream().filter(z -> !managedIds.contains(z.id) && lists(z, entry)).toList();
        return others.isEmpty() ? sources : sources.stream().filter(s -> others.stream().noneMatch(z -> covers(z, s))).toList();
    }

    /** True if [zone] contains or touches [source]; Grow to fit offers to cover the rest of one it only touches. */
    private static boolean covers(Zone zone, ZoneFit.Source source) {
        return zone.box().inflate(1).intersects(source.box().aabb());
    }

    /** The sources switching Here on for [entry] makes zones for: the busiest {@link CoreConfig#maxZones()} not covered yet. */
    private static List<ZoneFit.Source> hereSources(KindEntry entry) {
        return busiest(uncovered(entry, sourcesOf(entry)));
    }

    /** True if [entry] has more sources than Here makes zones for. */
    public static boolean hasMoreSources(KindEntry entry) {
        return uncovered(entry, sourcesOf(entry)).size() > ScanSettings.maxZones();
    }

    /** The zones the latest scan made that it still adjusts, in this world. */
    public static List<Zone> managedZones() {
        List<Zone> managed = new ArrayList<>();
        for (String id : managedIds) {
            Zone zone = CoreConfig.zoneById(id);
            if (zone != null && CoreConfig.isInCurrentWorld(zone)) managed.add(zone);
        }
        return managed;
    }

    /** Zones that hide things here for the keys [keys]: the latest scan's, and any containing or touching where they were seen. */
    public static List<Zone> zonesAround(Collection<KindEntry> keys) {
        Set<Zone> zones = new LinkedHashSet<>(managedZones());
        for (KindEntry key : keys) zones.addAll(touching(key));
        return List.copyOf(zones);
    }

    private static final Map<KindEntry, List<Zone>> touchingCache = new HashMap<>();
    private static int touchingStamp;

    /** Zones in this world containing or touching a block where the scan saw what [entry] covers; worked out once per change. */
    private static List<Zone> touching(KindEntry entry) {
        int stamp = Objects.hash(CoreConfig.revision(), Scan.generation());
        if (stamp != touchingStamp) {
            touchingCache.clear();
            touchingStamp = stamp;
        }
        return touchingCache.computeIfAbsent(entry, e -> {
            Set<BlockPos> blocks = Scan.spawnBlocksFor(e);
            return CoreConfig.zonesHere().stream().filter(zone -> touchesAny(zone, blocks)).toList();
        });
    }

    /** What Here's switches read for [kind] while it makes new zones: the zones containing or touching where a key was seen. */
    static ResultTree.Hiding hiding(FilterKind kind) {
        KindRules rules = KindRules.of(kind);
        return new ResultTree.Hiding() {
            @Override
            public Collection<String> entries(String key) {
                List<String> entries = new ArrayList<>();
                for (Zone zone : touching(new KindEntry(kind, key))) entries.addAll(zone.on(kind));
                return entries;
            }

            @Override
            public boolean everySpot(String key, Predicate<String> which) {
                KindEntry seen = new KindEntry(kind, key);
                List<Zone> hiding = touching(seen).stream()
                    .filter(z -> z.on(kind).stream().anyMatch(e -> which.test(e) && rules.entryMatches(e, key))).toList();
                return !hiding.isEmpty() && busiest(sourcesOf(seen)).stream().allMatch(s -> hiding.stream().anyMatch(z -> covers(z, s)));
            }
        };
    }

    /** Zones containing or touching a block where one of the keys [keys] was seen. */
    static List<Zone> zonesTouching(Collection<KindEntry> keys) {
        Set<Zone> zones = new LinkedHashSet<>();
        for (KindEntry key : keys) zones.addAll(touching(key));
        return List.copyOf(zones);
    }

    /** Zones listing [entry], switched on or off: the latest scan's, and any around where the scan saw what it covers. */
    public static List<Zone> zonesFor(KindEntry entry) {
        List<Zone> zones = new ArrayList<>();
        for (Zone zone : CoreConfig.zonesHere()) {
            if (!lists(zone, entry)) continue;
            if (managedIds.contains(zone.id) || touching(entry).contains(zone)) zones.add(zone);
        }
        return zones;
    }

    private static boolean touchesAny(Zone zone, Iterable<BlockPos> blocks) {
        AABB near = zone.box().inflate(1);
        for (BlockPos block : blocks) if (near.contains(block.getX() + 0.5, block.getY() + 0.5, block.getZ() + 0.5)) return true;
        return false;
    }

    /**
     * The zones [entries] would be hidden in with Here switched on, as boxes: those already listing them that the latest
     * scan didn't make, and their other sources merged with each other and with the zones it made, as {@link #hide}
     * would. Worked out once per change.
     */
    public static List<ZoneFit.Box> hereBoxes(List<KindEntry> entries) {
        int stamp = Objects.hash(CoreConfig.revision(), Scan.generation(), ScanSettings.sourceDistance(), ScanSettings.mergePercent(), ScanSettings.maxZones());
        if (stamp != hereBoxesStamp) {
            hereBoxesCache.clear();
            hereBoxesStamp = stamp;
        }
        return hereBoxesCache.computeIfAbsent(List.copyOf(entries), FittedZones::planHereBoxes);
    }

    private static List<ZoneFit.Box> planHereBoxes(List<KindEntry> entries) {
        Set<Zone> others = new LinkedHashSet<>();
        for (KindEntry entry : entries) zonesFor(entry).stream().filter(z -> !managedIds.contains(z.id)).forEach(others::add);
        List<ZoneFit.Box> boxes = new ArrayList<>(others.stream().map(ZoneFit.Box::of).toList());
        List<KindEntry> added = entries.stream().filter(FittedZones::needsZones).toList();
        if (added.isEmpty()) return List.copyOf(boxes);
        Regroup.Plan plan = plan(added);
        for (ZoneFit.Merged group : plan.groups()) {
            if (group.members().stream().anyMatch(i -> added.contains(plan.members().get(i).entry()))) boxes.add(group.box());
        }
        return List.copyOf(boxes);
    }

    /** True if switching Here on for [entry] makes or refits zones of the latest scan. */
    private static boolean needsZones(KindEntry entry) {
        return zonesFor(entry).stream().anyMatch(z -> managedIds.contains(z.id)) || !hereSources(entry).isEmpty();
    }

    /**
     * True if switching Here on for [entries], some of them on already, would change nothing: each is on in a zone at
     * every source it gets one for. A folder can be partly on even so, when it has more sources than zones.
     */
    static boolean nothingToAdd(List<KindEntry> entries) {
        boolean on = false;
        for (KindEntry entry : entries) {
            List<Zone> zones = zonesFor(entry).stream().filter(z -> z.on(entry.kind()).contains(entry.entry())).toList();
            if (!busiest(sourcesOf(entry)).stream().allMatch(s -> zones.stream().anyMatch(z -> covers(z, s)))) return false;
            on |= !zones.isEmpty();
        }
        return on;
    }

    /** Where switching on Here would put zones for [entries], or the zones they are in: see {@link #hereBoxes}. */
    public static List<AABB> previewFor(List<KindEntry> entries) {
        return hereBoxes(entries).stream().map(ZoneFit.Box::aabb).toList();
    }

    /**
     * Hides [entries] in fitted zones, one per source, merged with zones they overlap enough. An entry already listed
     * in zones here is switched back on in them and gets zones for the sources they don't cover; if the latest scan's
     * zones list it, it is hidden at every source again, including any the player switched off or deleted.
     */
    static void hide(List<KindEntry> entries) {
        CoreConfig.batch(() -> {
            List<KindEntry> added = new ArrayList<>();
            for (KindEntry entry : entries) {
                for (Zone zone : zonesFor(entry)) CoreConfig.setHiddenInZone(zone, entry.kind(), entry.entry(), true);
                if (!needsZones(entry)) continue;
                added.add(entry);
                fittedTo.put(entry, blocksToHide(entry));
            }
            if (!added.isEmpty()) regroup(added);
        });
    }

    /**
     * Deletes the entries of [kind] that [which] accepts from the zones around the keys [keys]; the latest scan's
     * zones regroup.
     */
    static void show(FilterKind kind, Collection<String> keys, Predicate<String> which) {
        CoreConfig.batch(() -> {
            boolean managed = false;
            fittedTo.keySet().removeIf(e -> e.kind().equals(kind) && which.test(e.entry()));
            for (Zone zone : zonesAround(keys.stream().map(k -> new KindEntry(kind, k)).toList())) {
                if (zone.on(kind).stream().noneMatch(which) && zone.off(kind).stream().noneMatch(which)) continue;
                CoreConfig.showInZone(zone, kind, which);
                managed |= managedIds.contains(zone.id);
            }
            if (managed) regroup(List.of());
        });
    }

    /**
     * Entries of [from] that [which] accepts were moved to [to] (a row's mode changed): what the latest scan fitted
     * them to and where it placed them follow, so its zones keep regrouping them as before.
     */
    static void changeKind(FilterKind from, FilterKind to, Predicate<String> which) {
        Map<KindEntry, Map<BlockPos, Integer>> moved = new HashMap<>();
        fittedTo.entrySet().removeIf(e -> {
            if (!e.getKey().kind().equals(from) || !which.test(e.getKey().entry())) return false;
            moved.put(new KindEntry(to, e.getKey().entry()), e.getValue());
            return true;
        });
        fittedTo.putAll(moved);
        placed = placed.stream().map(p -> p.entry().kind().equals(from) && which.test(p.entry().entry())
            ? new Regroup.Placed(p.zoneId(), new KindEntry(to, p.entry().entry()), p.box()) : p).toList();
        grouped.clear();
        blocksCache.clear();
        hereBoxesCache.clear();
    }

    /** Regroups the zones the latest scan made after a setting changed. */
    static void settingsChanged() {
        if (!managedZones().isEmpty()) regroup(List.of());
    }

    /** Called when the player edits [zone] by hand, so it keeps its size and entries from now on. */
    static void stopFitting(Zone zone) {
        if (zone != null) managedIds.remove(zone.id);
    }

    /** A zone that hides a key but misses some spots where it showed, and the box covering them too. */
    public record Growth(Zone zone, ZoneFit.Box box) {}

    /**
     * For a key that showed despite the rules: a zone in this world that hides it, with the box it would grow to so it
     * also covers the spots where the key showed next to it ({@link ZoneFit#growNear}: within
     * {@link CoreConfig#sourceDistance()} blocks, or that close to other such spots). Spots farther away are a separate
     * source and stay out. Of several such zones, the one growing least. Null if there is none. Zones the latest scan
     * still fits are left to it.
     */
    public static Growth growthFor(FilterKind kind, String key) {
        ScanResult result = Scan.result(kind, key);
        if (result == null || result.appeared().isEmpty()) return null;
        KindRules rules = KindRules.of(kind);
        Growth best = null;
        for (Zone zone : CoreConfig.zonesHere()) {
            if (managedIds.contains(zone.id) || zone.on(kind).stream().noneMatch(e -> rules.entryMatches(e, key))) continue;
            ZoneFit.Box current = ZoneFit.Box.of(zone);
            ZoneFit.Box grown = ZoneFit.growNear(current, result.appeared().keySet(), ScanSettings.sourceDistance());
            if (grown.sameBlocks(current)) continue;
            if (best == null || grown.volume() - current.volume() < best.box.volume() - best.zone.volume()) best = new Growth(zone, grown);
        }
        return best;
    }

    /** Grows the zone in [growth]; it keeps that size, as if edited by hand. */
    public static void grow(Growth growth) {
        if (growth == null || CoreConfig.zoneById(growth.zone().id) == null) return;
        Scan.stopFitting(growth.zone());
        growth.box().applyTo(growth.zone());
        CoreConfig.changed();
    }

    // ---------------------------------------------------------------- Regrouping

    /**
     * Rebuilds the zones the latest scan made from the entries they list (plus [added]): each entry gets a box per
     * source, as the player left it (switched off or deleted stays so, see {@link Regroup}), and boxes overlapping
     * enough merge ({@link ZoneFit#merge}). Zones are reused where they overlap a group's
     * box (then where they list one of its entries), created when needed, and deleted when no longer needed.
     */
    private static void regroup(List<KindEntry> added) {
        CoreConfig.batch(() -> applyPlan(plan(added)));
    }

    private static Regroup.Plan plan(List<KindEntry> added) {
        return Regroup.plan(managedZones(), placed, added, entry -> {
            Map<BlockPos, Integer> blocks = added.contains(entry) ? null : fittedTo.get(entry);
            List<ZoneFit.Source> all = blocks == null ? sourcesOf(entry) : sources(entry, blocks);
            return busiest(uncovered(entry, all)).stream().map(ZoneFit.Source::box).toList();
        }, ScanSettings.mergePercent(), Scan.ruleKinds());
    }

    /** Makes the managed zones match [plan]: reuses, resizes, creates and deletes zones. */
    private static void applyPlan(Regroup.Plan plan) {
        List<Regroup.Member> members = plan.members();
        List<Zone> unused = new ArrayList<>(plan.managed());
        List<String> zoneIds = new ArrayList<>();
        EntryPattern.TagCheck tags = KindRules.tags();
        capped = false;
        for (ZoneFit.Merged zoneGroup : plan.groups()) {
            List<Regroup.Member> group = zoneGroup.members().stream().map(members::get).toList();
            ZoneFit.Box box = zoneGroup.box();
            capped |= box.capped();
            Zone zone = reusable(unused, group, box);
            if (zone == null) {
                zone = CoreConfig.createZone(box.minX(), box.minY(), box.minZ(), box.width(), box.height(), box.length());
                if (zone == null) return;
                managedIds.add(zone.id);
            }
            unused.remove(zone);
            box.applyTo(zone);
            zoneIds.add(zone.id);
            for (FilterKind kind : Scan.ruleKinds()) {
                Set<String> on = new LinkedHashSet<>();
                Set<String> off = new LinkedHashSet<>();
                for (Regroup.Member m : group) if (m.entry().kind().equals(kind)) (m.on() ? on : off).add(m.entry().entry());
                // A group switched on in the zone makes narrower entries in it redundant.
                on.removeIf(e -> on.stream().anyMatch(o -> !o.equals(e) && EntryPattern.covers(kind, o, e, tags)));
                off.removeIf(e -> on.stream().anyMatch(o -> EntryPattern.covers(kind, o, e, tags)));
                zone.set(kind, new ArrayList<>(on), new ArrayList<>(off));
            }
        }
        for (Zone zone : unused) {
            CoreConfig.deleteZone(zone);
            managedIds.remove(zone.id);
        }
        placed = Regroup.placedAfter(plan, zoneIds);
        CoreConfig.changed();
    }

    /**
     * The unused zone to keep for [group] in [groupBox], so zones keep their names and colors: the one overlapping it
     * most, else one listing its largest entry, else one listing any of its entries. Null if none: make a zone.
     */
    private static Zone reusable(List<Zone> unused, List<Regroup.Member> group, ZoneFit.Box groupBox) {
        AABB box = groupBox.aabb();
        Zone best = null;
        double bestOverlap = 0;
        for (Zone zone : unused) {
            if (!zone.box().intersects(box)) continue;
            AABB overlap = zone.box().intersect(box);
            double volume = overlap.getXsize() * overlap.getYsize() * overlap.getZsize();
            if (volume > bestOverlap) {
                best = zone;
                bestOverlap = volume;
            }
        }
        if (best != null) return best;
        KindEntry lead = group.get(0).entry();
        for (Zone zone : unused) if (lists(zone, lead)) return zone;
        for (Zone zone : unused) if (group.stream().anyMatch(m -> lists(zone, m.entry()))) return zone;
        return null;
    }

    private static boolean lists(Zone zone, KindEntry entry) {
        return zone.on(entry.kind()).contains(entry.entry()) || zone.off(entry.kind()).contains(entry.entry());
    }
}
