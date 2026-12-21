package renderfilter;

import filtercore.api.FilterKind;
import filtercore.api.ScanResult;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the Scan page's render scanners record while a scan runs ({@link RenderScanner}): for every block entity and
 * entity within the scan's radius, its type, the blocks where it was drawn or hidden (counted per frame, for Here's
 * zones), and the time inside its renderer (self time, from {@link RenderProfiler}'s call stack). Objects that made no
 * renderer call (Flywheel draws them, or they were out of view) are added when the scan ends, by walking what is loaded
 * within the radius, so the list and Here's zones cover the whole area whichever way the player looked.
 * Render thread only, like the dispatchers that feed it.
 */
final class RenderScan {

    /** One type within the radius. */
    private static final class TypeStat {
        long ns;
        final Set<Object> shown = Collections.newSetFromMap(new IdentityHashMap<>());
        final Set<Object> hidden = Collections.newSetFromMap(new IdentityHashMap<>());
        /** Frames drawn or hidden per block ({@link BlockPos#asLong}), kept as plain longs: this runs per object per frame. */
        final Long2IntOpenHashMap shownBlocks = new Long2IntOpenHashMap();
        final Long2IntOpenHashMap allBlocks = new Long2IntOpenHashMap();
        boolean flywheel;
    }

    private static boolean running;
    private static Vec3 center = Vec3.ZERO;
    private static double radiusSq;
    private static long frames;
    private static final Map<Object, TypeStat> STATS = new IdentityHashMap<>();
    /** Results of the last scan, kept until the next starts so each kind's scanner can take its own. */
    private static List<ScanResult> collected = List.of();

    private RenderScan() {}

    static boolean running() {
        return running;
    }

    static void start(Vec3 at, int radius) {
        STATS.clear();
        collected = List.of();
        center = at;
        radiusSq = (double) radius * radius;
        frames = 0;
        running = true;
    }

    static void stop() {
        running = false;
        STATS.clear();
    }

    /** At the start of every frame. */
    static void onFrame() {
        if (running) frames++;
    }

    /** True if a point is within the radius of the running scan. */
    static boolean inArea(double x, double y, double z) {
        return running && center.distanceToSqr(x, y, z) <= radiusSq;
    }

    /** [object] of [type] at the point, drawn ([hidden] false) or skipped by the rules, inside the radius. */
    static void seen(Object type, Object object, double x, double y, double z, boolean hidden) {
        TypeStat stat = STATS.computeIfAbsent(type, t -> new TypeStat());
        long block = BlockPos.asLong(Mth.floor(x), Mth.floor(y), Mth.floor(z));
        if (stat.allBlocks.size() < ScanResult.MAX_BLOCKS || stat.allBlocks.containsKey(block)) stat.allBlocks.addTo(block, 1);
        if (hidden) {
            stat.hidden.add(object);
        } else {
            stat.shown.add(object);
            if (stat.shownBlocks.size() < ScanResult.MAX_BLOCKS || stat.shownBlocks.containsKey(block)) stat.shownBlocks.addTo(block, 1);
        }
    }

    /** Self time of one renderer call of [type] inside the radius. */
    static void timed(Object type, long ns) {
        TypeStat stat = STATS.get(type);
        if (stat != null) stat.ns += ns;
    }

    /** Stops recording and sums up, once; later calls until the next scan give the same results. */
    static List<ScanResult> finish(FilterKind kind) {
        if (running) {
            running = false;
            addUnseen();
            collected = results();
            STATS.clear();
        }
        return collected.stream().filter(r -> r.kind().equals(kind)).toList();
    }

    /** Adds the objects within the radius that made no renderer call: Flywheel's, and those out of view. */
    private static void addUnseen() {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        boolean flywheel = Flywheel.drawing(level);
        RenderRules rules = RenderFilter.rules();
        int chunks = (int) Math.ceil(Math.sqrt(radiusSq) / 16) + 1;
        SectionPos at = SectionPos.of(BlockPos.containing(center));
        for (int cx = at.x() - chunks; cx <= at.x() + chunks; cx++) {
            for (int cz = at.z() - chunks; cz <= at.z() + chunks; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunk(cx, cz, false);
                if (chunk == null) continue;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    Vec3 pos = be.getBlockPos().getCenter();
                    if (inRadius(pos.x, pos.y, pos.z)) unseen(be.getType(), be, pos, rules.hides(be), flywheel && Flywheel.visualized(be.getType()));
                }
            }
        }
        Entity camera = Minecraft.getInstance().getCameraEntity();
        for (Entity entity : level.entitiesForRendering()) {
            if (entity == camera || !inRadius(entity.getX(), entity.getY(), entity.getZ())) continue;
            unseen(entity.getType(), entity, entity.position(), rules.hides(entity), flywheel && Flywheel.visualized(entity.getType()));
        }
    }

    private static boolean inRadius(double x, double y, double z) {
        return center.distanceToSqr(x, y, z) <= radiusSq;
    }

    private static void unseen(Object type, Object object, Vec3 pos, boolean hidden, boolean flywheel) {
        TypeStat stat = STATS.get(type);
        if (stat != null && (stat.shown.contains(object) || stat.hidden.contains(object))) return;
        seen(type, object, pos.x, pos.y, pos.z, hidden);
        if (flywheel) STATS.get(type).flywheel = true;
    }

    /** Types drawn by Flywheel in the last scan, by kind and id, for their rows' measure and tooltip. */
    private static final Set<String> flywheelKeys = new java.util.HashSet<>();

    static boolean drawnByFlywheel(FilterKind kind, String key) {
        return flywheelKeys.contains(kind.id() + "|" + key);
    }

    private static List<ScanResult> results() {
        flywheelKeys.clear();
        double f = Math.max(1, frames);
        List<ScanResult> list = new ArrayList<>();
        for (Map.Entry<Object, TypeStat> e : STATS.entrySet()) {
            FilterKind kind;
            String id;
            if (e.getKey() instanceof BlockEntityType<?> t) {
                kind = RenderKinds.BLOCK_ENTITY;
                id = String.valueOf(BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(t));
            } else if (e.getKey() instanceof EntityType<?> t) {
                kind = RenderKinds.ENTITY;
                id = String.valueOf(BuiltInRegistries.ENTITY_TYPE.getKey(t));
            } else {
                continue;
            }
            TypeStat s = e.getValue();
            Set<Object> all = Collections.newSetFromMap(new IdentityHashMap<>());
            all.addAll(s.shown);
            all.addAll(s.hidden);
            int hiddenOnly = (int) s.hidden.stream().filter(o -> !s.shown.contains(o)).count();
            if (s.flywheel) flywheelKeys.add(kind.id() + "|" + id);
            Map<BlockPos, Integer> allBlocks = blocks(s.allBlocks);
            list.add(new ScanResult(kind, id, all.size(), hiddenOnly, s.ns / 1e6 / f, box(allBlocks), nearest(allBlocks),
                allBlocks, blocks(s.shownBlocks)));
        }
        return List.copyOf(list);
    }

    /** Counts per block as the core's results keep them. */
    private static Map<BlockPos, Integer> blocks(Long2IntOpenHashMap counts) {
        Map<BlockPos, Integer> out = new HashMap<>(counts.size() * 2);
        for (Long2IntMap.Entry e : counts.long2IntEntrySet()) out.put(BlockPos.of(e.getLongKey()), e.getIntValue());
        return Map.copyOf(out);
    }

    private static AABB box(Map<BlockPos, Integer> blocks) {
        AABB box = null;
        for (BlockPos pos : blocks.keySet()) box = box == null ? new AABB(pos) : box.minmax(new AABB(pos));
        return box == null ? new AABB(BlockPos.containing(center)) : box;
    }

    private static double nearest(Map<BlockPos, Integer> blocks) {
        double best = Double.MAX_VALUE;
        for (BlockPos pos : blocks.keySet()) best = Math.min(best, Math.sqrt(center.distanceToSqr(pos.getCenter())));
        return best == Double.MAX_VALUE ? 0 : best;
    }
}
