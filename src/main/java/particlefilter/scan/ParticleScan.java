package particlefilter.scan;

import filtercore.config.PfConfig;
import filtercore.config.Zone;
import filtercore.filter.EntryPattern;
import filtercore.scan.SpawnRecorder;
import filtercore.scan.ZoneFit;
import filtercore.world.GameWorld;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import particlefilter.filter.FilterRules;
import particlefilter.filter.ParticleKey;
import particlefilter.filter.ParticlePattern;
import particlefilter.filter.SpawnObservers;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Records which particles spawn near the block under the crosshair for a few seconds, and where: both those that
 * appeared and those the rules hid, so players can see what is left once their rules are in place. Results list
 * particles that appeared first, most frequent first; typed particles are keyed by particle type id, particles created
 * without a type by class name.
 *
 * The "Here" column hides particles either in one existing zone (the one at the scanned block, or another the player
 * picks) or in new zones fitted to each source of the particle ({@link FittedZones}).
 */
public final class ParticleScan {

    private static final Logger LOGGER = LoggerFactory.getLogger("Particle Filter");

    /**
     * One particle the scan saw: how many spawned and how many of those the rules hid, the box they fill, how close the
     * nearest came, how many spawned in each block and how many appeared in each block. Block maps hold at most
     * {@link SpawnRecorder#MAX_BLOCKS} blocks of each kind.
     */
    public record Result(String particle, boolean typed, int count, int hiddenCount, AABB spawns, double nearest,
                         Map<BlockPos, Integer> spawnBlocks, Map<BlockPos, Integer> appeared) {
        /** True if the rules hid every one that spawned. */
        public boolean allHidden() {
            return hiddenCount == count;
        }
    }

    /** Radius of the running or last scan, in blocks ({@link PfConfig#scanRadius()} when it started). */
    private static int radius;

    private static final SpawnRecorder recorder = new SpawnRecorder();
    private static int ticksLeft;
    private static int durationTicks = 1;

    private static List<Result> results = List.of();
    private static BlockPos target;
    private static Component targetName = Component.empty();
    private static int generation;
    /** Existing zone the Here column uses; null means new zones fitted to each source. */
    private static String hereZoneId;
    /** Zone Here used before switching to new zones, offered to switch back to. */
    private static String previousZoneId;

    private ParticleScan() {}

    public static boolean isRunning() {
        return recorder.isRunning();
    }

    public static int secondsLeft() {
        return (ticksLeft + 19) / 20;
    }

    /** How far the running scan is, from 0 to 1. */
    public static float progress() {
        return isRunning() ? 1 - ticksLeft / (float) durationTicks : 0;
    }

    public static List<Result> results() {
        return results;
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
            .orElse(Component.translatable("particlefilter.scan.target_you"));
        target = BlockPos.containing(at);
        results = List.of();
        FittedZones.reset(); // zones from earlier scans keep their particles but are no longer resized
        previousZoneId = null;
        Zone existing = zonesAtTarget().stream().findFirst().orElse(null);
        hereZoneId = existing == null ? null : existing.id;
        durationTicks = ticksLeft = ScanSettings.scanSeconds() * 20;
        radius = ScanSettings.scanRadius();
        recorder.start(at, radius);
        generation++;
    }

    /** Forgets the running scan and the results, e.g. after leaving the world they belong to. */
    public static void reset() {
        recorder.stop();
        results = List.of();
        target = null;
        hereZoneId = null;
        previousZoneId = null;
        FittedZones.reset();
        generation++;
    }

    /** Records spawns while a scan runs; {@code ParticleFilter.init} adds it to {@link SpawnObservers}. */
    public static SpawnObservers.Observer observer() {
        return OBSERVER;
    }

    private static final SpawnObservers.Observer OBSERVER = new SpawnObservers.Observer() {
        @Override
        public boolean isObserving() {
            return recorder.isRunning();
        }

        @Override
        public void spawned(String key, boolean typed, double x, double y, double z, boolean hidden) {
            recorder.record(key, typed, x, y, z, hidden);
        }
    };

    public static void tick() {
        if (!recorder.isRunning() || --ticksLeft > 0) return;
        recorder.stop();
        List<Result> list = new ArrayList<>();
        for (SpawnRecorder.Recorded r : recorder.collect()) {
            SpawnRecorder.Spawns all = r.all();
            int hiddenCount = r.hidden() == null ? 0 : r.hidden().count();
            list.add(new Result(r.particle(), r.typed(), all.count(), hiddenCount, all.box(), all.nearest(), blocks(all), blocks(r.shown())));
        }
        list.sort(Comparator.comparing(Result::allHidden).thenComparing(Comparator.comparingInt(Result::count).reversed()));
        results = List.copyOf(list);
        FittedZones.resultsChanged();
        generation++;
        list.forEach(r -> LOGGER.info("Scan: {} x {}{}, {} hidden", r.count(), r.particle(), r.typed() ? "" : " (untyped)", r.hiddenCount()));
    }

    private static Map<BlockPos, Integer> blocks(SpawnRecorder.Spawns spawns) {
        return spawns == null ? Map.of() : Map.copyOf(spawns.blockCounts());
    }

    /** What the last scan recorded for [particle], or null if it didn't see it. */
    public static Result result(String particle) {
        for (Result r : results) if (r.particle().equals(particle)) return r;
        return null;
    }

    // ---------------------------------------------------------------- Here

    /**
     * Zones here containing or touching the scanned block: those containing it first, then smallest first. Fitted
     * zones only cover where particles spawned, which is often next to the block rather than in it.
     */
    public static List<Zone> zonesAtTarget() {
        if (target == null) return List.of();
        AABB around = new AABB(target).inflate(1);
        return PfConfig.zonesHere().stream().filter(z -> z.box().intersects(around))
            .sorted(Comparator.comparing((Zone z) -> !z.contains(target)).thenComparingLong(Zone::volume)).toList();
    }

    /** The existing zone Here hides particles in, or null when Here makes new zones fitted to each source. */
    public static Zone hereZone() {
        Zone zone = PfConfig.zoneById(hereZoneId);
        return zone != null && PfConfig.isInCurrentWorld(zone) ? zone : null;
    }

    /**
     * What the Here button switches to: from a zone, always new zones; from new zones, back to the zone used before
     * (or the smallest zone around the scanned block that this scan didn't make). Null means new zones, and also "nothing to switch to" while
     * Here already makes new zones with no zone around.
     */
    public static Zone nextHereChoice() {
        if (hereZone() != null) return null;
        Zone previous = PfConfig.zoneById(previousZoneId);
        if (previous != null && PfConfig.isInCurrentWorld(previous)) return previous;
        // Not a zone this scan made itself: Here already hides particles in those.
        List<Zone> managed = FittedZones.managedZones();
        return zonesAtTarget().stream().filter(z -> !managed.contains(z)).findFirst().orElse(null);
    }

    public static void cycleHere() {
        Zone current = hereZone();
        Zone next = nextHereChoice();
        if (current != null) previousZoneId = current.id;
        if (next != null) stopFitting(next); // particles are added to it as it is from now on
        hereZoneId = next == null ? null : next.id;
    }

    /**
     * [node]'s Here switch: what Here's zone hides, or the zones around where its particles spawned. With new zones, a
     * particle they hide at only some of the sources Here makes zones for is partly on.
     */
    public static ResultTree.Coverage hereCoverage(ResultTree.Node node) {
        Zone zone = hereZone();
        EntryPattern.TagCheck tags = FilterRules.tags();
        return zone != null ? ResultTree.coverage(node, key -> zone.on(ParticlePattern.KIND), tags) : ResultTree.coverage(node, FittedZones.HIDING, tags);
    }

    /**
     * Switches [node] on or off in Here: its rules added, or every entry it owns deleted ({@link ResultTree#owns}).
     * Switching on a partly on node whose rules already have every zone they get switches it off, as nothing is left to add.
     */
    public static void setHere(ResultTree.Node node, boolean hidden) {
        if (target == null || node.rules.isEmpty()) return;
        Zone zone = hereZone();
        EntryPattern.TagCheck tags = FilterRules.tags();
        PfConfig.batch(() -> {
            if (zone != null && hidden) node.rules.forEach(rule -> PfConfig.setHiddenInZone(zone, ParticlePattern.KIND, rule, true));
            else if (zone != null) PfConfig.showInZone(zone, ParticlePattern.KIND, e -> ResultTree.owns(node, e, tags));
            else if (hidden && !FittedZones.nothingToAdd(node.rules)) FittedZones.hide(node.rules);
            else FittedZones.show(node.leaves, e -> ResultTree.owns(node, e, tags));
        });
    }

    /** Switches [node] on or off everywhere: its rules added, or every entry it owns deleted. */
    public static void setEverywhere(ResultTree.Node node, boolean hidden) {
        if (node.rules.isEmpty()) return;
        EntryPattern.TagCheck tags = FilterRules.tags();
        PfConfig.batch(() -> {
            if (hidden) node.rules.forEach(rule -> PfConfig.setHiddenEverywhere(ParticlePattern.KIND, rule, true));
            else PfConfig.showEverywhere(ParticlePattern.KIND, e -> ResultTree.owns(node, e, tags));
        });
    }

    /** The zones Here reads that hide some of [node]'s particles: Here's zone, or zones around where they spawned. */
    public static List<Zone> zonesHiding(ResultTree.Node node) {
        Zone zone = hereZone();
        List<Zone> around = zone != null ? List.of(zone) : FittedZones.zonesTouching(node.leaves);
        return around.stream().filter(z -> z.on(ParticlePattern.KIND).stream().anyMatch(e -> node.leaves.stream().anyMatch(l -> FilterRules.entryMatches(e, l)))).toList();
    }

    /** How many zones Here hides [entries] in, or would if switched on. */
    public static int hereZoneCount(List<String> entries) {
        return hereZone() != null ? 1 : FittedZones.hereBoxes(entries).size();
    }

    /** Where switching on Here would put zones for [entries]; empty when Here uses an existing zone. */
    public static List<AABB> previewFor(List<String> entries) {
        return hereZone() != null ? List.of() : FittedZones.previewFor(entries);
    }

    /** What the last scan recorded for the particles [entry] covers: one particle's result, or each in a group. */
    static List<Result> resultsFor(String entry) {
        Result exact = result(entry);
        return exact != null ? List.of(exact) : results.stream().filter(r -> FilterRules.entryMatches(entry, r.particle())).toList();
    }

    /** Where the particles [entry] covers spawned in the last scan, hidden or not. */
    static Set<BlockPos> spawnBlocksFor(String entry) {
        Set<BlockPos> blocks = new HashSet<>();
        for (Result r : resultsFor(entry)) blocks.addAll(r.spawnBlocks().keySet());
        return blocks;
    }

    /** Called when the player edits [zone] by hand, so no scan resizes it any more. */
    public static void stopFitting(Zone zone) {
        FittedZones.stopFitting(zone);
    }

    /** Marks the scanned block, where new zones start, before any particle is switched on. */
    public static AABB newZonePreview() {
        if (target == null) return null;
        return ZoneFit.fit(target, List.of()).aabb();
    }

    /** Changes how far apart spots may be and still count as one source, and regroups the latest scan's zones. */
    public static void setSourceDistance(int blocks) {
        PfConfig.batch(() -> {
            ScanSettings.setSourceDistance(blocks);
            FittedZones.settingsChanged();
        });
    }

    /** Changes how many zones Here makes per particle at most, and regroups the latest scan's zones. */
    public static void setMaxZones(int zones) {
        PfConfig.batch(() -> {
            ScanSettings.setMaxZones(zones);
            FittedZones.settingsChanged();
        });
    }

    /** Changes how much zones must overlap to merge, and regroups the latest scan's zones. */
    public static void setMergePercent(int percent) {
        PfConfig.batch(() -> {
            ScanSettings.setMergePercent(percent);
            FittedZones.settingsChanged();
        });
    }

    /**
     * Like {@link #setMergePercent}, but nothing is written to the file: for each step while the slider is dragged,
     * so zones follow it live. The drag ends with {@link #setMergePercent}, which saves.
     */
    public static void previewMergePercent(int percent) {
        PfConfig.unsaved(() -> {
            ScanSettings.setMergePercent(percent);
            FittedZones.settingsChanged();
        });
    }

    /**
     * Names of the rules hiding [particle] at the blocks it spawned at, [spawnBlocks], right now: "Everywhere" and the
     * names of zones holding one of them. Rules for groups it belongs to count too, such as the particle from any block
     * or a mod's particles ({@link FilterRules#entryMatches}).
     */
    public static List<String> hiddenBy(String particle, Collection<BlockPos> spawnBlocks) {
        List<String> by = new ArrayList<>();
        if (anyMatches(PfConfig.hiddenEverywhere(ParticlePattern.KIND), particle)) {
            by.add(Component.translatable("particlefilter.scan.col_everywhere").getString());
        }
        for (Zone zone : PfConfig.zonesHere()) {
            if (anyMatches(zone.on(ParticlePattern.KIND), particle) && zone.containsAny(spawnBlocks)) by.add("\"" + zone.name + "\"");
        }
        return by;
    }

    private static boolean anyMatches(List<String> entries, String particle) {
        for (String entry : entries) if (FilterRules.entryMatches(entry, particle)) return true;
        return false;
    }

    /** Short display name: see {@link ParticleKey#displayName}. */
    public static String displayName(String particle) {
        return ParticleKey.displayName(particle);
    }
}
