package renderfilter;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.engine_room.flywheel.api.backend.Backend;
import dev.engine_room.flywheel.api.backend.BackendManager;
import dev.engine_room.flywheel.api.visualization.VisualizationManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.chunk.LevelChunk;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Per-type render cost, for any mod: times every BlockEntityRenderer and EntityRenderer call made through the vanilla
 * dispatchers (self time: a renderer that draws another object through a dispatcher doesn't get charged for it), and
 * counts the objects Flywheel draws instead. Render thread only; costs nothing while not running.
 *
 * <p>What the timing covers is the CPU time inside each renderer call, mostly building vertices. Not covered: the
 * buffer upload and GPU draw (flushed later for all types together), and work a renderer defers until later in the
 * frame. Flywheel's cost is GPU time and can't be split by type on the CPU; it is measured by hiding.
 *
 * <p>The same hooks feed the Scan page's render scan ({@link RenderScan}) with each object's position, while one runs.
 */
public final class RenderProfiler {

    private static boolean active;
    private static final Map<Object, Stat> STATS = new IdentityHashMap<>();
    private static long frames, firstFrame, lastFrame;

    // A stack, because renderers can call the dispatchers again (an entity on a block entity, a block entity inside a
    // contraption entity). Self time = elapsed - time spent in nested calls.
    private static final int MAX_DEPTH = 64;
    private static final long[] START = new long[MAX_DEPTH], CHILD = new long[MAX_DEPTH];
    private static final Object[] TYPE = new Object[MAX_DEPTH];
    private static final boolean[] SHADOW = new boolean[MAX_DEPTH];
    /** Whether the call is within the running scan's radius ({@link RenderScan}). */
    private static final boolean[] IN_SCAN = new boolean[MAX_DEPTH];
    private static int depth;

    private static final MethodHandle IRIS_SHADOW_PASS = irisShadowPass();

    private RenderProfiler() {}

    private static final class Stat {
        long mainNs, shadowNs, mainCalls, shadowCalls, skipped;
    }

    public static boolean active() {
        return active;
    }

    public static void start() {
        STATS.clear();
        frames = 0;
        firstFrame = lastFrame = 0;
        depth = 0;
        active = true;
    }

    /** At the start of every frame. */
    public static void onFrame() {
        RenderScan.onFrame();
        if (!active) {
            depth = 0; // a renderer that threw last frame mustn't leave the stack unbalanced
            return;
        }
        long now = System.nanoTime();
        if (firstFrame == 0) firstFrame = now;
        else frames++;
        lastFrame = now;
        depth = 0; // a renderer that threw last frame mustn't leave the stack unbalanced
    }

    // ------------------------------------------------------------------ Hooks (called from the dispatcher mixins)

    /**
     * A renderer call for [object] of [type] at the point starts. While a profile or a scan runs, every call is pushed,
     * so nested calls balance; only those within the scan's radius count for it.
     */
    public static void enter(Object type, Object object, double x, double y, double z) {
        if (!(active && firstFrame != 0) && !RenderScan.running() || !RenderSystem.isOnRenderThread()) return;
        boolean inScan = RenderScan.inArea(x, y, z);
        if (inScan) RenderScan.seen(type, object, x, y, z, false);
        if (depth >= MAX_DEPTH) {
            depth++;
            return;
        }
        IN_SCAN[depth] = inScan;
        TYPE[depth] = type;
        CHILD[depth] = 0;
        SHADOW[depth] = shadowPass();
        START[depth] = System.nanoTime();
        depth++;
    }

    /** A renderer call ends. */
    public static void exit() {
        if (depth == 0 || !RenderSystem.isOnRenderThread()) return;
        long now = System.nanoTime();
        depth--;
        if (depth >= MAX_DEPTH) return;
        long elapsed = now - START[depth];
        long self = Math.max(0, elapsed - CHILD[depth]);
        if (depth > 0) CHILD[depth - 1] += elapsed;
        if (IN_SCAN[depth]) RenderScan.timed(TYPE[depth], self);
        if (!active) return;
        Stat stat = STATS.computeIfAbsent(TYPE[depth], t -> new Stat());
        if (SHADOW[depth]) {
            stat.shadowNs += self;
            stat.shadowCalls++;
        } else {
            stat.mainNs += self;
            stat.mainCalls++;
        }
    }

    /** A call for [object] of [type] at the point that the filter cancelled. */
    public static void skipped(Object type, Object object, double x, double y, double z) {
        if (!RenderSystem.isOnRenderThread()) return;
        if (RenderScan.inArea(x, y, z)) RenderScan.seen(type, object, x, y, z, true);
        if (!active || firstFrame == 0) return;
        STATS.computeIfAbsent(type, t -> new Stat()).skipped++;
    }

    /** Whether Iris is drawing its shadow pass. */
    static boolean shadowPass() {
        if (IRIS_SHADOW_PASS == null) return false;
        try {
            return (boolean) IRIS_SHADOW_PASS.invokeExact();
        } catch (Throwable t) {
            return false;
        }
    }

    /** Iris's "is the shadow pass rendering" as a handle, found by reflection so Iris stays optional; null without Iris. */
    private static MethodHandle irisShadowPass() {
        try {
            Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Object instance = api.getMethod("getInstance").invoke(null);
            return MethodHandles.publicLookup().findVirtual(api, "isRenderingShadowPass", MethodType.methodType(boolean.class))
                .bindTo(instance).asType(MethodType.methodType(boolean.class));
        } catch (ReflectiveOperationException | LinkageError e) {
            return null;
        }
    }

    /** Whether an Iris shader pack is in use (by reflection); false without Iris. */
    public static boolean shadersInUse() {
        try {
            Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Object instance = api.getMethod("getInstance").invoke(null);
            return (boolean) api.getMethod("isShaderPackInUse").invoke(instance);
        } catch (ReflectiveOperationException | LinkageError e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ The report

    /** One type's row. Times and counts are per frame, averaged over the profile. */
    public record Row(String kind, String id, double mainMs, double shadowMs, double calls, double skipped, int loaded,
                      int flywheelVisuals, int flywheelHidden) {
        public double totalMs() {
            return mainMs + shadowMs;
        }

        public double usPerCall() {
            return calls == 0 ? 0 : totalMs() * 1000 / calls;
        }
    }

    public record Report(long frames, double seconds, double meanFrameMs, String backend, boolean shaders, int renderDistance,
                         int flywheelBlockVisuals, int flywheelEntityVisuals, List<Row> rows) {

        public double totalRendererMs() {
            return rows.stream().mapToDouble(Row::totalMs).sum();
        }

        public Row row(String id) {
            return rows.stream().filter(r -> r.id.equals(id)).findFirst().orElse(null);
        }

        public static final String CAVEAT = "Renderer ms = CPU time inside each renderer call (mostly building vertices), "
            + "self time only. Not included: the buffer upload and GPU draw (done later for all types together), and work "
            + "a renderer defers until later in the frame. Under Iris the shadow pass is a separate column. Flywheel-drawn "
            + "types cost GPU time that can't be split by type: they show a visual count; measure them by hiding "
            + "(/renderfilter type add <id>, then /renderfilter bench).";

        public String header() {
            return String.format(Locale.ROOT, "%d frames in %.1f s, mean frame %.2f ms (%.0f FPS); Flywheel %s; shaders %s; "
                    + "render distance %d; Flywheel visuals: %d block entities, %d entities; renderer total %.2f ms/frame",
                frames, seconds, meanFrameMs, meanFrameMs > 0 ? 1000 / meanFrameMs : 0, backend, shaders ? "on" : "off",
                renderDistance, flywheelBlockVisuals, flywheelEntityVisuals, totalRendererMs());
        }

        public List<String> table(int limit) {
            List<String> out = new ArrayList<>();
            out.add(String.format(Locale.ROOT, "%-44s %-6s %9s %9s %9s %8s %8s %7s %7s", "type", "kind", "ms/frame",
                "shadow ms", "calls/f", "us/call", "skip/f", "loaded", "fw vis"));
            int n = 0;
            for (Row r : rows) {
                if (n++ >= limit) break;
                out.add(String.format(Locale.ROOT, "%-44s %-6s %9.3f %9.3f %9.1f %8.2f %8.1f %7d %7s", r.id, r.kind, r.mainMs,
                    r.shadowMs, r.calls, r.usPerCall(), r.skipped, r.loaded,
                    r.flywheelVisuals < 0 ? "-" : r.flywheelHidden > 0 ? r.flywheelVisuals + "/" + r.flywheelHidden + "h" : String.valueOf(r.flywheelVisuals)));
            }
            return out;
        }
    }

    /** Stops profiling and sums up. Call on the render thread. */
    public static Report stop() {
        active = false;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        double seconds = frames == 0 ? 0 : (lastFrame - firstFrame) / 1e9;
        double meanMs = frames == 0 ? 0 : seconds * 1000 / frames;
        double f = Math.max(1, frames);
        boolean flywheelOn = level != null && VisualizationManager.supportsVisualization(level);

        // How many of each type are loaded around the player (Flywheel makes one visual per loaded visualized object).
        Map<Object, Integer> loaded = new HashMap<>();
        if (level != null) {
            int r = mc.options.getEffectiveRenderDistance();
            SectionPos center = SectionPos.of(mc.gameRenderer.getMainCamera().getBlockPosition());
            for (int cx = center.x() - r; cx <= center.x() + r; cx++) {
                for (int cz = center.z() - r; cz <= center.z() + r; cz++) {
                    LevelChunk chunk = level.getChunkSource().getChunk(cx, cz, false);
                    if (chunk == null) continue;
                    for (BlockEntity be : chunk.getBlockEntities().values()) loaded.merge(be.getType(), 1, Integer::sum);
                }
            }
            for (Entity entity : level.entitiesForRendering()) loaded.merge(entity.getType(), 1, Integer::sum);
        }

        List<Row> rows = new ArrayList<>();
        int blockVisuals = 0, entityVisuals = 0;
        java.util.Set<Object> types = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        types.addAll(STATS.keySet());
        types.addAll(loaded.keySet());
        for (Object type : types) {
            Stat s = STATS.getOrDefault(type, new Stat());
            int count = loaded.getOrDefault(type, 0);
            boolean visualized;
            String kind, id;
            if (type instanceof BlockEntityType<?> t) {
                visualized = FlywheelHook.visualized(t);
                kind = "block";
                id = String.valueOf(BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(t));
            } else if (type instanceof EntityType<?> t) {
                visualized = FlywheelHook.visualized(t);
                kind = "entity";
                id = String.valueOf(BuiltInRegistries.ENTITY_TYPE.getKey(t));
            } else {
                continue;
            }
            int visuals = flywheelOn && visualized ? count : -1;
            int hidden = visuals > 0 ? FlywheelHook.hiddenVisuals(type) : 0;
            if (visuals > 0) {
                if (type instanceof BlockEntityType<?>) blockVisuals += visuals;
                else entityVisuals += visuals;
            }
            if (s.mainCalls + s.shadowCalls + s.skipped == 0 && visuals <= 0) continue; // loaded but never drawn here
            rows.add(new Row(kind, id, s.mainNs / 1e6 / f, s.shadowNs / 1e6 / f, (s.mainCalls + s.shadowCalls) / f,
                s.skipped / f, count, visuals, hidden));
        }
        rows.sort(Comparator.comparingDouble(Row::totalMs).reversed()
            .thenComparing(Comparator.comparingInt(Row::flywheelVisuals).reversed()).thenComparing(Row::id));
        STATS.clear();
        String backend = String.valueOf(Backend.REGISTRY.getId(BackendManager.currentBackend()));
        return new Report(frames, seconds, meanMs, backend, shadersInUse(), mc.options.getEffectiveRenderDistance(),
            blockVisuals, entityVisuals, List.copyOf(rows));
    }
}
