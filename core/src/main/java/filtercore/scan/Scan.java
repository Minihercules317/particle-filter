package filtercore.scan;

import filtercore.api.ScanResult;
import filtercore.api.FilterKind;
import filtercore.api.ModuleRegistries;
import filtercore.api.RuleMode;
import filtercore.api.Scanner;
import filtercore.config.CoreConfig;
import filtercore.config.Zone;
import filtercore.api.EntryPattern;
import filtercore.filter.KindRules;
import filtercore.world.GameWorld;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The Scan page's scan: for a few seconds, every added {@link Scanner} records what is near the block under the
 * crosshair (particles that spawn, block entities and entities drawn...), both what showed and what the rules hid, so
 * players can see what is left once their rules are in place. Results list each kind's things that showed first,
 * heaviest first.
 *
 * The "Here" column hides things either in one existing zone (the one at the scanned block, or another the player
 * picks) or in new zones fitted to each source of what a switch covers ({@link FittedZones}).
 */
public final class Scan {

    /** Radius of the running or last scan, in blocks ({@link ScanSettings#scanRadius()} when it started). */
    private static int radius;

    private static boolean running;
    private static int ticksLeft;
    private static int durationTicks = 1;

    private static List<ScanResult> results = List.of();
    private static BlockPos target;
    private static Component targetName = Component.empty();
    private static int generation;
    /** Existing zone the Here column uses; null means new zones fitted to each source. */
    private static String hereZoneId;
    /** Zone Here used before switching to new zones, offered to switch back to. */
    private static String previousZoneId;
    /** The mode picked for each row (by {@link ResultTree.Node#id}) while no rule covers it; kept for the session. */
    private static final Map<String, FilterKind> chosenModes = new HashMap<>();

    private Scan() {}

    /** The scanners added, in the order their results are listed. */
    public static List<Scanner> scanners() {
        return ModuleRegistries.SCANNERS.all();
    }

    /** The kinds of the scanners added. */
    public static List<FilterKind> kinds() {
        return scanners().stream().map(Scanner::kind).toList();
    }

    /** Every kind a scan's rules may be entries of: each scanner's, and the kinds of its modes ({@link Scanner#modes}). */
    public static List<FilterKind> ruleKinds() {
        Set<FilterKind> kinds = new LinkedHashSet<>();
        for (Scanner scanner : scanners()) {
            kinds.add(scanner.kind());
            for (RuleMode mode : scanner.modes()) kinds.add(mode.kind());
        }
        return List.copyOf(kinds);
    }

    /** The kind whose results entries of [kind] cover: [kind] itself, or the kind of the scanner that has it as a mode. */
    public static FilterKind scannedKind(FilterKind kind) {
        for (Scanner scanner : scanners()) {
            if (scanner.kind().equals(kind)) return kind;
            for (RuleMode mode : scanner.modes()) if (mode.kind().equals(kind)) return scanner.kind();
        }
        return kind;
    }

    /** The scanner of [kind], or null if none is added. */
    public static Scanner scanner(FilterKind kind) {
        for (Scanner scanner : scanners()) if (scanner.kind().equals(kind)) return scanner;
        return null;
    }

    public static boolean isRunning() {
        return running;
    }

    public static int secondsLeft() {
        return (ticksLeft + 19) / 20;
    }

    /** How far the running scan is, from 0 to 1. */
    public static float progress() {
        return isRunning() ? 1 - ticksLeft / (float) durationTicks : 0;
    }

    /** What the last scan saw, each kind's in the order of {@link #scanners()}. */
    public static List<ScanResult> results() {
        return results;
    }

    /** What the last scan saw of [kind]. */
    public static List<ScanResult> results(FilterKind kind) {
        return results.stream().filter(r -> r.kind().equals(kind)).toList();
    }

    /** How far from its center the running or last scan records, in blocks. */
    public static int radius() {
        return radius;
    }

    /** Block the last scan was centered on; Here works around it. Null before the first scan. */
    public static BlockPos target() {
        return target;
    }

    /** What the last scan was centered on: the block's name, or the player. */
    public static Component targetName() {
        return targetName;
    }

    /** Increases whenever a scan starts or finishes, so screens know to refresh. */
    public static int generation() {
        return generation;
    }

    /** Starts scanning around the block under the crosshair, or around the player when not looking at a block. */
    public static void start() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        Optional<BlockPos> block = GameWorld.targetedBlock();
        Vec3 at = block.map(BlockPos::getCenter).orElse(mc.player.getEyePosition());
        targetName = block.map(pos -> mc.level.getBlockState(pos).getBlock().getName())
            .orElse(Component.translatable("filtercore.scan.target_you"));
        target = BlockPos.containing(at);
        results = List.of();
        FittedZones.reset(); // zones from earlier scans keep their entries but are no longer resized
        previousZoneId = null;
        Zone existing = zonesAtTarget().stream().findFirst().orElse(null);
        hereZoneId = existing == null ? null : existing.id;
        durationTicks = ticksLeft = ScanSettings.scanSeconds() * 20;
        radius = ScanSettings.scanRadius();
        for (Scanner scanner : scanners()) scanner.stop();
        for (Scanner scanner : scanners()) scanner.start(at, radius);
        running = true;
        generation++;
    }

    /** Forgets the running scan and the results, e.g. after leaving the world they belong to. */
    public static void reset() {
        if (running) for (Scanner scanner : scanners()) scanner.stop();
        running = false;
        results = List.of();
        target = null;
        hereZoneId = null;
        previousZoneId = null;
        FittedZones.reset();
        generation++;
    }

    /** Counts down a running scan and collects the results when it ends; in the core's tick work. */
    public static void tick() {
        if (!running || --ticksLeft > 0) return;
        running = false;
        List<ScanResult> all = new ArrayList<>();
        for (Scanner scanner : scanners()) {
            List<ScanResult> list = new ArrayList<>(scanner.finish());
            list.sort(Comparator.comparing(ScanResult::allHidden).thenComparing(Comparator.comparingDouble(ScanResult::weight).reversed()));
            all.addAll(list);
        }
        results = List.copyOf(all);
        FittedZones.resultsChanged();
        generation++;
    }

    /** What the last scan recorded for [key] of [kind], or null if it didn't see it. */
    public static ScanResult result(FilterKind kind, String key) {
        for (ScanResult r : results) if (r.kind().equals(kind) && r.key().equals(key)) return r;
        return null;
    }

    /**
     * The last scan's results as one tree: each kind's folders ({@link ResultTree#build}), under a heading per kind when
     * more than one kind has results, or when the one that has them has a heading switch ({@link Scanner#headingRules}).
     */
    public static List<ResultTree.Node> tree() {
        List<List<ResultTree.Node>> byKind = new ArrayList<>();
        List<Scanner> listed = new ArrayList<>();
        for (Scanner scanner : scanners()) {
            List<ResultTree.Item> items = results(scanner.kind()).stream()
                .map(r -> new ResultTree.Item(r.key(), r.count(), r.weight(), r.allHidden())).toList();
            if (items.isEmpty()) continue;
            byKind.add(ResultTree.build(scanner.kind(), items));
            listed.add(scanner);
        }
        if (byKind.size() == 1 && listed.get(0).headingRules().isEmpty()) return byKind.get(0);
        List<ResultTree.Node> tree = new ArrayList<>();
        for (int i = 0; i < byKind.size(); i++) tree.add(ResultTree.heading(listed.get(i).kind(), listed.get(i).headingRules(), byKind.get(i)));
        return tree;
    }

    // ---------------------------------------------------------------- Here

    /**
     * Zones here containing or touching the scanned block: those containing it first, then smallest first. Fitted
     * zones only cover where things were seen, which is often next to the block rather than in it.
     */
    public static List<Zone> zonesAtTarget() {
        if (target == null) return List.of();
        AABB around = new AABB(target).inflate(1);
        return CoreConfig.zonesHere().stream().filter(z -> z.box().intersects(around))
            .sorted(Comparator.comparing((Zone z) -> !z.contains(target)).thenComparingLong(Zone::volume)).toList();
    }

    /** The existing zone Here hides things in, or null when Here makes new zones fitted to each source. */
    public static Zone hereZone() {
        Zone zone = CoreConfig.zoneById(hereZoneId);
        return zone != null && CoreConfig.isInCurrentWorld(zone) ? zone : null;
    }

    /**
     * What the Here button switches to: from a zone, always new zones; from new zones, back to the zone used before
     * (or the smallest zone around the scanned block that this scan didn't make). Null means new zones, and also
     * "nothing to switch to" while Here already makes new zones with no zone around.
     */
    public static Zone nextHereChoice() {
        if (hereZone() != null) return null;
        Zone previous = CoreConfig.zoneById(previousZoneId);
        if (previous != null && CoreConfig.isInCurrentWorld(previous)) return previous;
        // Not a zone this scan made itself: Here already hides things in those.
        List<Zone> managed = FittedZones.managedZones();
        return zonesAtTarget().stream().filter(z -> !managed.contains(z)).findFirst().orElse(null);
    }

    public static void cycleHere() {
        Zone current = hereZone();
        Zone next = nextHereChoice();
        if (current != null) previousZoneId = current.id;
        if (next != null) stopFitting(next); // entries are added to it as it is from now on
        hereZoneId = next == null ? null : next.id;
    }

    private static List<KindEntry> entries(ResultTree.Node node) {
        FilterKind kind = ruleKind(node);
        return node.rules.stream().map(rule -> new KindEntry(kind, rule)).toList();
    }

    // ---------------------------------------------------------------- Modes

    /** The ways [node]'s rules may apply ({@link Scanner#modes}); empty if its kind has one way only. */
    public static List<RuleMode> modes(ResultTree.Node node) {
        Scanner scanner = scanner(node.kind);
        return scanner == null || node.rules.isEmpty() ? List.of() : scanner.modes();
    }

    /** The modes [kind] is one of (a scanner's {@link Scanner#modes}), or empty. */
    public static List<RuleMode> modesOf(FilterKind kind) {
        for (Scanner scanner : scanners()) {
            if (scanner.modes().stream().anyMatch(m -> m.kind().equals(kind))) return scanner.modes();
        }
        return List.of();
    }

    /** Moves the Everywhere entry [entry] of [from] to [to] (another mode), switched on or off as it was. */
    public static void moveEverywhere(FilterKind from, String entry, FilterKind to) {
        boolean on = CoreConfig.isHiddenEverywhere(from, entry);
        CoreConfig.batch(() -> {
            CoreConfig.setHiddenEverywhere(from, entry, false);
            CoreConfig.setHiddenEverywhere(to, entry, true);
            if (!on) CoreConfig.setEverywhereOn(to, entry, false);
            FittedZones.changeKind(from, to, entry::equals);
        });
    }

    /** Moves [zone]'s entry [entry] of [from] to [to] (another mode), switched on or off as it was. */
    public static void moveInZone(Zone zone, FilterKind from, String entry, FilterKind to) {
        boolean on = zone.on(from).contains(entry);
        CoreConfig.batch(() -> {
            CoreConfig.setHiddenInZone(zone, from, entry, false);
            CoreConfig.setHiddenInZone(zone, to, entry, true);
            if (!on) CoreConfig.setZoneEntryOn(zone, to, entry, false);
            FittedZones.changeKind(from, to, entry::equals);
        });
    }

    /** [node]'s current mode, or null if its kind has none. */
    public static RuleMode mode(ResultTree.Node node) {
        FilterKind kind = ruleKind(node);
        for (RuleMode mode : modes(node)) if (mode.kind().equals(kind)) return mode;
        return null;
    }

    /**
     * The kind [node]'s switches read and add entries to: its own without modes; else the first mode whose rules cover
     * one of its keys, everywhere or in a zone around where they were seen; else the mode picked for it, or the first.
     */
    public static FilterKind ruleKind(ResultTree.Node node) {
        List<RuleMode> modes = modes(node);
        if (modes.isEmpty()) return node.kind;
        for (RuleMode mode : modes) if (!covering(node, mode.kind()).isEmpty()) return mode.kind();
        FilterKind chosen = chosenModes.get(node.id);
        return chosen != null ? chosen : modes.get(0).kind();
    }

    /**
     * True while [node]'s mode can't change: rules it doesn't own (a folder above it, a group listed by hand) cover its
     * keys in its mode, so moving its own wouldn't change how they are filtered.
     */
    public static boolean modeLocked(ResultTree.Node node) {
        EntryPattern.TagCheck tags = KindRules.tags();
        return covering(node, ruleKind(node)).stream().anyMatch(e -> !ResultTree.owns(node, e, tags));
    }

    /**
     * Switches [node] to its next mode: the entries it owns of its current mode's kind, everywhere and in the zones
     * around it, move to the next mode's kind, switched on or off as they were. Remembered for the row while no rule
     * covers it. Nothing happens while locked ({@link #modeLocked}).
     */
    public static void cycleMode(ResultTree.Node node) {
        List<RuleMode> modes = modes(node);
        if (modes.size() < 2 || modeLocked(node)) return;
        FilterKind from = ruleKind(node);
        int at = 0;
        for (int i = 0; i < modes.size(); i++) if (modes.get(i).kind().equals(from)) at = i;
        FilterKind to = modes.get((at + 1) % modes.size()).kind();
        chosenModes.put(node.id, to);
        EntryPattern.TagCheck tags = KindRules.tags();
        Predicate<String> owned = e -> ResultTree.owns(node, e, tags);
        CoreConfig.batch(() -> {
            for (String e : CoreConfig.hiddenEverywhere(from)) if (owned.test(e)) {
                CoreConfig.setHiddenEverywhere(from, e, false);
                CoreConfig.setHiddenEverywhere(to, e, true);
            }
            for (String e : CoreConfig.disabledEverywhere(from)) if (owned.test(e)) {
                CoreConfig.setHiddenEverywhere(from, e, false);
                CoreConfig.setHiddenEverywhere(to, e, true);
                CoreConfig.setEverywhereOn(to, e, false);
            }
            for (Zone zone : zonesAround(node)) {
                for (String e : List.copyOf(zone.on(from))) if (owned.test(e)) {
                    CoreConfig.setHiddenInZone(zone, from, e, false);
                    CoreConfig.setHiddenInZone(zone, to, e, true);
                }
                for (String e : List.copyOf(zone.off(from))) if (owned.test(e)) {
                    CoreConfig.setHiddenInZone(zone, from, e, false);
                    CoreConfig.setHiddenInZone(zone, to, e, true);
                    CoreConfig.setZoneEntryOn(zone, to, e, false);
                }
            }
            FittedZones.changeKind(from, to, owned);
        });
    }

    /** The switched-on entries of [kind] matching one of [node]'s keys, everywhere and in the zones around it. */
    private static List<String> covering(ResultTree.Node node, FilterKind kind) {
        KindRules rules = KindRules.of(kind);
        Predicate<String> matches = e -> node.leaves.stream().anyMatch(key -> rules.entryMatches(e, key));
        List<String> found = new ArrayList<>(CoreConfig.hiddenEverywhere(kind).stream().filter(matches).toList());
        for (Zone zone : zonesAround(node)) zone.on(kind).stream().filter(matches).forEach(found::add);
        return found;
    }

    /** The zones Here reads for [node]: Here's zone, the latest scan's, and those around where its keys were seen. */
    private static List<Zone> zonesAround(ResultTree.Node node) {
        Set<Zone> zones = new LinkedHashSet<>();
        Zone here = hereZone();
        if (here != null) zones.add(here);
        zones.addAll(FittedZones.zonesAround(node.leaves.stream().map(l -> new KindEntry(node.kind, l)).toList()));
        return List.copyOf(zones);
    }

    /**
     * [node]'s Here switch: what Here's zone hides, or the zones around where its keys were seen. With new zones, a key
     * they hide at only some of the sources Here makes zones for is partly on.
     */
    public static ResultTree.Coverage hereCoverage(ResultTree.Node node) {
        Zone zone = hereZone();
        EntryPattern.TagCheck tags = KindRules.tags();
        FilterKind kind = ruleKind(node);
        return zone != null ? ResultTree.coverage(node, key -> zone.on(kind), tags) : ResultTree.coverage(node, FittedZones.hiding(kind), tags);
    }

    /**
     * Switches [node] on or off in Here: its rules added, or every entry it owns deleted ({@link ResultTree#owns}).
     * Switching on a partly on node whose rules already have every zone they get switches it off, as nothing is left to add.
     */
    public static void setHere(ResultTree.Node node, boolean hidden) {
        if (target == null || node.rules.isEmpty()) return;
        Zone zone = hereZone();
        EntryPattern.TagCheck tags = KindRules.tags();
        List<KindEntry> entries = entries(node);
        FilterKind kind = ruleKind(node);
        CoreConfig.batch(() -> {
            if (zone != null && hidden) node.rules.forEach(rule -> CoreConfig.setHiddenInZone(zone, kind, rule, true));
            else if (zone != null) CoreConfig.showInZone(zone, kind, e -> ResultTree.owns(node, e, tags));
            else if (hidden && !FittedZones.nothingToAdd(entries)) FittedZones.hide(entries);
            else FittedZones.show(kind, node.leaves, e -> ResultTree.owns(node, e, tags));
        });
    }

    /** Switches [node] on or off everywhere: its rules added, or every entry it owns deleted. */
    public static void setEverywhere(ResultTree.Node node, boolean hidden) {
        if (node.rules.isEmpty()) return;
        EntryPattern.TagCheck tags = KindRules.tags();
        FilterKind kind = ruleKind(node);
        CoreConfig.batch(() -> {
            if (hidden) node.rules.forEach(rule -> CoreConfig.setHiddenEverywhere(kind, rule, true));
            else CoreConfig.showEverywhere(kind, e -> ResultTree.owns(node, e, tags));
        });
    }

    /** The zones Here reads that hide some of [node]'s keys: Here's zone, or zones around where they were seen. */
    public static List<Zone> zonesHiding(ResultTree.Node node) {
        Zone zone = hereZone();
        FilterKind kind = ruleKind(node);
        KindRules rules = KindRules.of(kind);
        List<Zone> around = zone != null ? List.of(zone) : FittedZones.zonesTouching(node.leaves.stream().map(l -> new KindEntry(node.kind, l)).toList());
        return around.stream().filter(z -> z.on(kind).stream().anyMatch(e -> node.leaves.stream().anyMatch(l -> rules.entryMatches(e, l)))).toList();
    }

    /** How many zones Here hides [node]'s rules in, or would if switched on. */
    public static int hereZoneCount(ResultTree.Node node) {
        return hereZone() != null ? 1 : FittedZones.hereBoxes(entries(node)).size();
    }

    /** Where switching on Here would put zones for [node]'s rules; empty when Here uses an existing zone. */
    public static List<AABB> previewFor(ResultTree.Node node) {
        return hereZone() != null ? List.of() : FittedZones.previewFor(entries(node));
    }

    /** Where switching on Here would put zones for the key [key] alone. */
    public static List<AABB> previewFor(FilterKind kind, String key) {
        return hereZone() != null ? List.of() : FittedZones.previewFor(List.of(new KindEntry(kind, key)));
    }

    /** What the last scan recorded for what [entry] covers: one key's result, or each in a group. */
    static List<ScanResult> resultsFor(KindEntry entry) {
        FilterKind kind = scannedKind(entry.kind());
        ScanResult exact = result(kind, entry.entry());
        if (exact != null) return List.of(exact);
        KindRules rules = KindRules.of(entry.kind());
        return results.stream().filter(r -> r.kind().equals(kind) && rules.entryMatches(entry.entry(), r.key())).toList();
    }

    /** Where the last scan saw what [entry] covers, hidden or not. */
    static Set<BlockPos> spawnBlocksFor(KindEntry entry) {
        Set<BlockPos> blocks = new HashSet<>();
        for (ScanResult r : resultsFor(entry)) blocks.addAll(r.spawnBlocks().keySet());
        return blocks;
    }

    /** Called when the player edits [zone] by hand, so no scan resizes it any more. */
    public static void stopFitting(Zone zone) {
        FittedZones.stopFitting(zone);
    }

    /** Marks the scanned block, where new zones start, before anything is switched on. */
    public static AABB newZonePreview() {
        if (target == null) return null;
        return ZoneFit.fit(target, List.of()).aabb();
    }

    /** Changes how far apart spots may be and still count as one source, and regroups the latest scan's zones. */
    public static void setSourceDistance(int blocks) {
        CoreConfig.batch(() -> {
            ScanSettings.setSourceDistance(blocks);
            FittedZones.settingsChanged();
        });
    }

    /** Changes how many zones Here makes per switch at most, and regroups the latest scan's zones. */
    public static void setMaxZones(int zones) {
        CoreConfig.batch(() -> {
            ScanSettings.setMaxZones(zones);
            FittedZones.settingsChanged();
        });
    }

    /** Changes how much zones must overlap to merge, and regroups the latest scan's zones. */
    public static void setMergePercent(int percent) {
        CoreConfig.batch(() -> {
            ScanSettings.setMergePercent(percent);
            FittedZones.settingsChanged();
        });
    }

    /**
     * Like {@link #setMergePercent}, but nothing is written to the file: for each step while the slider is dragged,
     * so zones follow it live. The drag ends with {@link #setMergePercent}, which saves.
     */
    public static void previewMergePercent(int percent) {
        CoreConfig.unsaved(() -> {
            ScanSettings.setMergePercent(percent);
            FittedZones.settingsChanged();
        });
    }

    /**
     * Names of the rules hiding [key] of [kind] at the blocks it was seen at, [blocks], right now: [everywhereName] and
     * the names of zones holding one of them. Rules for groups it belongs to count too, such as a mod's.
     */
    public static List<String> hiddenBy(FilterKind kind, String key, Collection<BlockPos> blocks, String everywhereName) {
        KindRules rules = KindRules.of(kind);
        List<String> by = new ArrayList<>();
        if (CoreConfig.hiddenEverywhere(kind).stream().anyMatch(e -> rules.entryMatches(e, key))) by.add(everywhereName);
        for (Zone zone : CoreConfig.zonesHere()) {
            if (zone.on(kind).stream().anyMatch(e -> rules.entryMatches(e, key)) && zone.containsAny(blocks)) by.add("\"" + zone.name + "\"");
        }
        return by;
    }
}
