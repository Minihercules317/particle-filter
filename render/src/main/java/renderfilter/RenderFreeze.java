package renderfilter;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Frozen but visible (prototype): a frozen block entity's renderer runs once, every vertex it writes is recorded
 * relative to the block, and from then on each frame replays the recording into the frame's buffers instead of running
 * the renderer. The object stays on screen, without its animation, at the cost of copying its vertices.
 *
 * <p>The vertices still go through the game's own buffers, so shader packs (Iris: its formats, programs and shadow
 * pass) treat them like any other block entity's. What a recording doesn't hold: anything a renderer draws outside the
 * buffer source it is given (deferred to later in the frame, or drawn on its own); such a renderer draws nothing while
 * recorded nothing, so it is left to run as usual.
 *
 * <p>A recording is made again when the block's state, its light or the camera's distance band changes (renderers may
 * draw less from far away), or when the server sends the block entity new data. Render thread only.
 *
 * <p>Two ways to draw a recording, to compare: {@link #gpu} off, its vertices are written into the frame's buffers
 * again (the renderer's own work skipped, the writing and upload not); on, the recordings of a chunk section's frozen
 * objects are merged and uploaded to the graphics card, one buffer per render type ({@link Section}), and drawn from
 * there after the block entities ({@link #flush}), so nothing is written per frame and a run of cables is one draw;
 * under Iris, the shadow pass's draws are made at the end of its block entities ({@code IrisShadowMixin}). A section is
 * merged again when one of its objects is recorded again or removed (at once) or relit (at most every
 * {@link #RELIGHT_NS}).
 */
public final class RenderFreeze {

    private static final Map<BlockEntity, Frozen> FROZEN = new IdentityHashMap<>();
    private static boolean recording;
    /**
     * Draw recordings from uploaded buffers; off ({@code -Drenderfilter.freezeReplay=true}), write them into the frame's
     * buffers again, which the bench showed saves nothing (kept to compare).
     */
    public static boolean gpu = !Boolean.getBoolean("renderfilter.freezeReplay");
    /** Chunk sections with frozen objects, by {@link SectionPos#asLong}. */
    private static final Map<Long, Section> SECTIONS = new java.util.HashMap<>();
    /** This frame's sections to draw, main pass and Iris's shadow pass, each with its pose. */
    private static final List<Section> QUEUE = new ArrayList<>(), SHADOW_QUEUE = new ArrayList<>();
    /** Set from any thread when the rules change: every recording is dropped at the next frame. */
    private static volatile boolean rulesChanged;
    private static long frameId;
    /** Debug counts: section merges (uploads), and draws made from merged buffers. */
    public static long merges, sectionDraws;
    /** The frame's start time; recordings not drawn for {@link #UNUSED_NS} are freed. */
    private static long now, lastSweep;
    private static final long UNUSED_NS = 10_000_000_000L;
    private static ClientLevel level;
    /** A recording larger than this (ints) isn't kept: the object is drawn as usual. */
    private static final int MAX_INTS = 1 << 20;

    /** Debug counts: recordings made, replays drawn, draws left to the renderer (nothing recorded or not recordable). */
    public static long records, replays, passed;
    /** Draws skipped because the object's frozen copy is of nothing ({@link #drawBlank}). */
    public static long blanks;

    /**
     * Block entity types whose renderer has drawn into the buffers it is given (a recording with vertices). For such a
     * type an empty recording means it drew nothing then (an idle cable), so its frozen copy is of nothing and its
     * renderer needn't run each frame. A type that has never drawn into them may draw later in the frame instead
     * (Mekanism's energy cube hands its core to its own pass), so its empty recordings stay with the renderer. What a
     * renderer does doesn't depend on the world, so this is kept for the whole game.
     */
    private static final Set<BlockEntityType<?>> DRAWS_INTO_BUFFERS = Collections.newSetFromMap(new IdentityHashMap<>());
    /** Why recordings were made: new, block state, light, distance band, new data from the server. */
    public static long recNew, recState, recBand, recData;
    /** Light changes seen at frozen objects, and how many of them patched and uploaded a copy again. */
    public static long lightChanges, recLight;
    /** Recordings that came out the same as the copy they replace (kept, nothing merged); work put off to a later frame. */
    public static long recSame, recDeferred, mergesDeferred;
    /**
     * Most time a frame spends recording, and merging sections; the rest waits for later frames, so freezing never
     * stalls a frame (flying past many objects, owner 2026-12-19). New objects are drawn as usual meanwhile, changed
     * ones from their old copy.
     */
    private static final long RECORD_BUDGET_NS = 1_000_000, MERGE_BUDGET_NS = 1_000_000;
    private static long recordNs, mergeNs;
    /** How far apart (blocks, or normal length) two recordings' positions may be and still count as the same picture. */
    private static final float SAME_TOLERANCE = 1e-3f;
    private static int lightSamples;
    private static final long RELIGHT_NS = 2_000_000_000L;

    private record Draw(VertexBuffer buffer, Matrix4f pose) {}

    /**
     * A pass's draws by render type, in the order the types first came; the lists are emptied and reused each pass, so
     * drawing allocates little per frame (render thread only).
     */
    private static final Map<RenderType, List<Draw>> BY_TYPE = new LinkedHashMap<>();

    /** Scratch for each draw's model-view matrix (render thread only). */
    private static final Matrix4f MODEL_VIEW = new Matrix4f();

    /** The rules changed (any thread): frozen objects may now be hidden or drawn as usual, so drop every recording. */
    public static void rulesChanged() {
        rulesChanged = true;
    }

    private RenderFreeze() {}

    /** Forgets every recording (new world). Render thread. */
    public static void clear() {
        for (Section sec : SECTIONS.values()) sec.close();
        SECTIONS.clear();
        FROZEN.clear();
        QUEUE.clear();
        SHADOW_QUEUE.clear();
    }

    /**
     * The client's world is going (leaving it, or another dimension): frees its recordings and lets go of the world,
     * which would otherwise stay in memory, uploads and all, until something frozen is drawn in the next one. Render
     * thread (the game's: the loader unloads the client's world there).
     */
    public static void worldUnloaded() {
        clear();
        level = null;
    }

    /** For the bench: true while a world or any recording is still held. */
    public static boolean holdsAnything() {
        return level != null || !FROZEN.isEmpty() || !SECTIONS.isEmpty();
    }

    /** Every frame: frees the uploaded buffers of objects not drawn for a while (unloaded, out of view). */
    public static void onFrame() {
        now = System.nanoTime();
        frameId++;
        recordNs = mergeNs = 0;
        QUEUE.clear();
        SHADOW_QUEUE.clear();
        if (rulesChanged && RenderSystem.isOnRenderThread()) {
            rulesChanged = false;
            clear();
        }
        if (now - lastSweep < 2_000_000_000L) return;
        lastSweep = now;
        for (Iterator<Frozen> it = FROZEN.values().iterator(); it.hasNext(); ) {
            Frozen f = it.next();
            if (now - f.lastFrame > UNUSED_NS) {
                leave(f);
                it.remove();
            }
        }
    }

    /**
     * The server sent new data [dataHash] (the packet's tag) for the block entity at [pos]: record it again, unless the
     * data is the same as last time (some mods send their block entities' data again and again unchanged).
     */
    public static void changed(Level world, BlockPos pos, int dataHash) {
        if (world == null || FROZEN.isEmpty()) return;
        BlockEntity be = world.getBlockEntity(pos);
        Frozen f = be == null ? null : FROZEN.get(be);
        if (f == null || f.hasData && f.dataHash == dataHash) return;
        f.stale = true;
        f.nextDataHash = dataHash;
    }

    public static int size() {
        return FROZEN.size();
    }

    /** Ints held by every recording (4 bytes each). */
    public static long ints() {
        long n = 0;
        for (Frozen f : FROZEN.values()) n += f.ops.length;
        return n;
    }

    /**
     * Draws [be], which the rules freeze: replays its recording, or records it now. Returns false to let the dispatcher
     * draw it as usual (while recording, or when nothing could be recorded).
     */
    public static boolean render(BlockEntityRenderDispatcher dispatcher, BlockEntity be, float partialTick, PoseStack poseStack,
                                 MultiBufferSource buffers) {
        if (recording || !RenderSystem.isOnRenderThread()) return false;
        Level world = be.getLevel();
        if (world == null) return false;
        if (world != level) {
            clear();
            level = world instanceof ClientLevel c ? c : null;
        }
        // Fast path, 7 frames of 8 (staggered per object): an unchanged object is drawn from its section, or left to
        // its renderer if nothing could be recorded, without looking up its renderer, view distance, light or distance
        // band, which cost more per object than drawing a merged copy. Those are checked on the 8th frame.
        Frozen known = FROZEN.get(be);
        if (known != null && !known.stale && known.state == be.getBlockState() && (frameId + known.stagger & 7) != 0) {
            known.lastFrame = now;
            if (known.ops.length == 0) return drawBlank(known);
            if (gpu && known.section != null) return drawFromSection(known, be, poseStack);
        }
        BlockEntityRenderer<BlockEntity> renderer = dispatcher.getRenderer(be);
        if (renderer == null || !be.getType().isValid(be.getBlockState())) return false;
        Vec3 camera = dispatcher.camera.getPosition();
        if (!renderer.shouldRender(be, camera)) return false; // the dispatcher won't draw it either (and counts the call)

        BlockPos pos = be.getBlockPos();
        double x = pos.getX() + 0.5, y = pos.getY() + 0.5, z = pos.getZ() + 0.5;
        int light = LevelRenderer.getLightColor(world, pos);
        double dist = Math.sqrt(camera.distanceToSqr(x, y, z));
        int band = 31 - Integer.numberOfLeadingZeros(Math.max(1, (int) dist));
        Frozen frozen = known;
        // Distance: recorded again only when the camera comes nearer than it was (a renderer may leave out details far
        // away); a copy made near still looks right farther away.
        boolean unchanged = frozen != null && !frozen.stale && frozen.state == be.getBlockState() && band >= frozen.band;
        if (unchanged && frozen.light != light) {
            // The light changed (a lamp or furnace nearby, the light engine catching up): the copy's own light values
            // are patched and uploaded again, without running the renderer, at most every RELIGHT_NS.
            lightChanges++;
            if (lightSamples < 40) {
                lightSamples++;
                RenderFilter.LOGGER.info("Freeze: light changed at {} ({}): block light {} -> {}, sky light {} -> {}", pos,
                    net.minecraft.core.registries.BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(be.getType()),
                    frozen.light >> 4 & 15, light >> 4 & 15, frozen.light >> 20 & 15, light >> 20 & 15);
            }
            if (now - frozen.relitAt >= RELIGHT_NS) {
                frozen.relight(light);
                frozen.relitAt = now;
                recLight++;
            }
        }
        if (unchanged && (frozen.light == light || now - frozen.relitAt < RELIGHT_NS)) {
            frozen.lastFrame = now;
            if (frozen.ops.length == 0) return drawBlank(frozen);
            if (gpu && frozen.section != null) return drawFromSection(frozen, be, poseStack);
            RenderProfiler.enter(be.getType(), be, x, y, z);
            {
                frozen.replay(poseStack.last(), buffers);
            }
            RenderProfiler.exit();
            replays++;
            return true;
        }
        // Over this frame's budget: a new object is drawn as usual, a changed one from its old copy, until a later frame.
        if (recordNs >= RECORD_BUDGET_NS) {
            recDeferred++;
            if (frozen == null || frozen.ops.length == 0) return false;
            frozen.lastFrame = now;
            if (gpu && frozen.section != null) return drawFromSection(frozen, be, poseStack);
            if (gpu) return false;
            frozen.replay(poseStack.last(), buffers);
            return true;
        }
        if (frozen == null) recNew++;
        else if (frozen.stale) recData++;
        else if (frozen.state != be.getBlockState()) recState++;
        else recBand++;
        long recordStart = System.nanoTime();

        // Record: the dispatcher draws it as usual (timed and scanned there), into buffers that keep a copy.
        Recorder recorder = new Recorder(buffers, poseStack.last());
        recording = true;
        try {
            dispatcher.render(be, partialTick, poseStack, recorder);
        } finally {
            recording = false;
        }
        records++;
        Frozen made = recorder.finish(be, be.getBlockState(), light, band);
        if (made.ops.length > 0) DRAWS_INTO_BUFFERS.add(be.getType());
        recordNs += System.nanoTime() - recordStart;
        made.lastFrame = now;
        if (frozen != null && frozen.sameAs(made)) {
            // The same picture (server data that changes nothing drawn, a nearer band that adds nothing): the copy stays
            // and its section isn't merged again.
            recSame++;
            frozen.state = made.state;
            frozen.band = Math.min(frozen.band, band);
            frozen.lastFrame = now;
            if (frozen.stale) {
                frozen.hasData = true;
                frozen.dataHash = frozen.nextDataHash;
                frozen.stale = false;
            }
            return true;
        }
        // A changed object keeps showing its old copy from the section until the section is merged with the new one.
        Section oldSection = frozen == null ? null : frozen.section;
        boolean covered = oldSection != null && (frozen.merged || frozen.covered);
        if (frozen != null) {
            Section old = frozen.section;
            leave(frozen);
            // Its old copy is in the section's buffer: if the new one draws nothing, merge now so it doesn't stay.
            if (old != null && made.ops.length == 0) old.urgent = true;
        }
        if (frozen != null && (frozen.stale || frozen.hasData)) {
            made.hasData = true;
            made.dataHash = frozen.stale ? frozen.nextDataHash : frozen.dataHash;
        }
        FROZEN.put(be, made);
        if (gpu && made.ops.length > 0) {
            Section sec = SECTIONS.computeIfAbsent(SectionPos.asLong(pos), Section::new);
            sec.members.add(made);
            sec.dirty = true;
            made.section = sec;
            // Its old copy is still in this section's buffer only if the section wasn't emptied and closed.
            made.covered = covered && sec == oldSection;
        }
        return true;
    }

    /** For the bench: true if objects of [type] have drawn into the buffers they were given ({@link #DRAWS_INTO_BUFFERS}). */
    public static boolean drawsIntoBuffers(BlockEntityType<?> type) {
        return DRAWS_INTO_BUFFERS.contains(type);
    }

    /**
     * [f]'s recording is empty: if its renderer drew nothing (no vertices, nothing unrecordable) and its type is known to
     * draw into its buffers, the copy is of nothing and nothing is drawn; else it is left to its renderer.
     */
    private static boolean drawBlank(Frozen f) {
        if (!f.blank || !DRAWS_INTO_BUFFERS.contains(f.be.getType())) {
            passed++;
            return false;
        }
        RenderProfiler.enter(f.be.getType(), f.be, f.pos.getX() + 0.5, f.pos.getY() + 0.5, f.pos.getZ() + 0.5);
        RenderProfiler.exit();
        blanks++;
        return true;
    }

    /**
     * Draws [f] from its section: queued for this pass. If the section's buffer doesn't hold it yet (a new object whose
     * merge was put off), it is drawn as usual meanwhile; the section is queued anyway, so it gets merged.
     */
    private static boolean drawFromSection(Frozen f, BlockEntity be, PoseStack poseStack) {
        BlockPos at = be.getBlockPos();
        f.lastFrame = now;
        f.section.queue(RenderProfiler.shadowPass(), poseStack.last().pose(), at);
        if (!f.merged && !f.covered) {
            passed++;
            return false;
        }
        RenderProfiler.enter(be.getType(), be, at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5);
        RenderProfiler.exit();
        replays++;
        return true;
    }

    /** [f] is no longer drawn from its section (recorded again, unused or removed): its section merges again. */
    private static void leave(Frozen f) {
        Section sec = f.section;
        if (sec == null) return;
        f.section = null;
        sec.members.remove(f);
        sec.dirty = true;
        if (sec.members.isEmpty()) {
            sec.close();
            SECTIONS.remove(sec.key);
        }
    }

    /**
     * Draws this frame's uploaded recordings (main pass, after the block entities): per render type, its state once,
     * then each buffer with its own model-view matrix.
     */
    public static void flush(Matrix4f modelView, Matrix4f projection) {
        draw(QUEUE, modelView, projection);
    }

    /** Draws the shadow pass's uploaded recordings (Iris, after its block entities). */
    public static void flushShadow(Matrix4f modelView, Matrix4f projection) {
        draw(SHADOW_QUEUE, modelView, projection);
    }

    private static void draw(List<Section> sections, Matrix4f modelView, Matrix4f projection) {
        if (sections.isEmpty()) return;
        boolean shadow = sections == SHADOW_QUEUE;
        Map<RenderType, List<Draw>> byType = BY_TYPE;
        for (int s = 0; s < sections.size(); s++) {
            Section sec = sections.get(s);
            // A removed object (block broken, chunk unloaded) must not stay on screen: merge without it now.
            for (Iterator<Frozen> it = sec.members.iterator(); it.hasNext(); ) {
                Frozen f = it.next();
                if (f.be.isRemoved()) {
                    it.remove();
                    f.section = null;
                    FROZEN.remove(f.be);
                    sec.dirty = true;
                    sec.urgent = true;
                }
            }
            if (sec.members.isEmpty()) {
                sec.close();
                SECTIONS.remove(sec.key);
                continue;
            }
            if (sec.dirty || sec.relit && now - sec.mergedAt >= RELIGHT_NS) {
                // Within this frame's budget, or at once when something removed must leave the screen.
                if (sec.urgent || mergeNs < MERGE_BUDGET_NS) {
                    long t0 = System.nanoTime();
                    sec.merge();
                    mergeNs += System.nanoTime() - t0;
                } else {
                    mergesDeferred++;
                }
            }
            Matrix4f pose = shadow ? sec.shadowPose : sec.mainPose;
            for (int i = 0; i < sec.types.length; i++) {
                if (sec.buffers[i] != null) byType.computeIfAbsent(sec.types[i], t -> new ArrayList<>()).add(new Draw(sec.buffers[i], pose));
            }
        }
        sections.clear();
        Matrix4f mv = MODEL_VIEW;
        for (Map.Entry<RenderType, List<Draw>> e : byType.entrySet()) {
            if (e.getValue().isEmpty()) continue;
            RenderType type = e.getKey();
            type.setupRenderState();
            ShaderInstance shader = RenderSystem.getShader();
            if (shader != null) {
                shader.setDefaultUniforms(type.mode(), modelView, projection, Minecraft.getInstance().getWindow());
                shader.apply();
                for (Draw d : e.getValue()) {
                    if (shader.MODEL_VIEW_MATRIX != null) {
                        shader.MODEL_VIEW_MATRIX.set(mv.set(modelView).mul(d.pose()));
                        shader.MODEL_VIEW_MATRIX.upload();
                    }
                    d.buffer().bind();
                    d.buffer().draw();
                    sectionDraws++;
                }
                VertexBuffer.unbind();
                shader.clear();
            }
            type.clearRenderState();
        }
        // Emptied now, not at the next pass, so they don't hold on to buffers a merge may close meanwhile.
        for (List<Draw> draws : byType.values()) draws.clear();
    }

    /**
     * A chunk section's frozen objects, merged: per render type one uploaded buffer, positions relative to the
     * section's origin. Drawn once per pass when any of its objects is drawn, with the pose that object's draw had,
     * moved to the origin; objects of the section culled this frame are drawn with it (the GPU's cost only).
     */
    private static final class Section {
        final long key;
        final int ox, oy, oz;
        final java.util.Set<Frozen> members = new java.util.LinkedHashSet<>();
        RenderType[] types = new RenderType[0];
        VertexBuffer[] buffers = new VertexBuffer[0];
        /**
         * dirty: merge before the next draw; relit: a member's light changed, merge at most every RELIGHT_NS; urgent:
         * merge this frame whatever the budget (something drawn from the buffer was removed).
         */
        boolean dirty, relit, urgent;
        long mergedAt, mainFrame, shadowFrame;
        final Matrix4f mainPose = new Matrix4f(), shadowPose = new Matrix4f();

        Section(long key) {
            this.key = key;
            ox = SectionPos.sectionToBlockCoord(SectionPos.x(key));
            oy = SectionPos.sectionToBlockCoord(SectionPos.y(key));
            oz = SectionPos.sectionToBlockCoord(SectionPos.z(key));
        }

        /** One of its objects at [pos] is drawn this frame with [pose]: draw the section (once per pass). */
        void queue(boolean shadow, Matrix4f pose, BlockPos pos) {
            if (shadow) {
                if (shadowFrame == frameId) return;
                shadowFrame = frameId;
                shadowPose.set(pose).translate(ox - pos.getX(), oy - pos.getY(), oz - pos.getZ());
                SHADOW_QUEUE.add(this);
            } else {
                if (mainFrame == frameId) return;
                mainFrame = frameId;
                mainPose.set(pose).translate(ox - pos.getX(), oy - pos.getY(), oz - pos.getZ());
                QUEUE.add(this);
            }
        }

        private static boolean containsSame(List<RenderType> types, RenderType type) {
            for (RenderType t : types) if (t == type) return true;
            return false;
        }

        /** Merges every member's recording into one buffer per render type and uploads them. */
        void merge() {
            close();
            List<RenderType> typeList = new ArrayList<>();
            // By identity: Iris wraps render types in objects that equal the type they wrap.
            for (Frozen f : members) {
                for (RenderType t : f.types) if (!containsSame(typeList, t)) typeList.add(t);
            }
            types = typeList.toArray(RenderType[]::new);
            ByteBufferBuilder[] bytes = new ByteBufferBuilder[types.length];
            Map<RenderType, BufferBuilder> byType = new IdentityHashMap<>();
            for (int i = 0; i < types.length; i++) {
                bytes[i] = new ByteBufferBuilder(16384);
                byType.put(types[i], new BufferBuilder(bytes[i], types[i].mode(), types[i].format()));
            }
            PoseStack at = new PoseStack();
            for (Frozen f : members) {
                at.pushPose();
                at.translate(f.pos.getX() - ox, f.pos.getY() - oy, f.pos.getZ() - oz);
                f.replay(at.last(), byType::get);
                at.popPose();
            }
            buffers = new VertexBuffer[types.length];
            for (int i = 0; i < types.length; i++) {
                MeshData mesh = byType.get(types[i]).build();
                if (mesh != null) {
                    VertexBuffer buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
                    buffer.bind();
                    buffer.upload(mesh);
                    buffers[i] = buffer;
                }
                bytes[i].close();
            }
            VertexBuffer.unbind();
            dirty = relit = urgent = false;
            for (Frozen f : members) {
                f.merged = true;
                f.covered = false;
            }
            mergedAt = now;
            merges++;
        }

        void close() {
            for (VertexBuffer b : buffers) if (b != null) b.close();
            buffers = new VertexBuffer[0];
            types = new RenderType[0];
        }
    }

    // ------------------------------------------------------------------ Recording

    private static final int GET = 0, VERTEX = 1, COLOR = 2, UV = 3, UV1 = 4, UV2 = 5, NORMAL = 6, BULK = 7;

    private static final class Frozen {
        final BlockEntity be;
        final BlockPos pos;
        /** The merged section it is drawn from (uploaded mode, recordings with vertices only). */
        Section section;
        BlockState state;
        int band;
        final int consumers;
        /** merged: its section's buffer holds this copy; covered: it holds the copy this one replaced, shown meanwhile. */
        boolean merged, covered;
        int light;
        long relitAt;
        /** Which of 8 frames does the full check (spread so not every object checks in the same frame). */
        final int stagger;
        final int[] ops;
        final RenderType[] types;
        /** The renderer drew nothing into its buffers (an empty recording that isn't empty for another reason). */
        final boolean blank;
        long lastFrame;
        /** The last data the server sent for it (hash), if any; stale: new data came, record again. */
        boolean hasData, stale;
        int dataHash, nextDataHash;

        Frozen(BlockEntity be, BlockState state, int light, int band, int[] ops, RenderType[] types, int consumers, boolean blank) {
            this.be = be;
            this.pos = be.getBlockPos().immutable();
            this.stagger = System.identityHashCode(be) & 7;
            this.state = state;
            this.light = light;
            this.band = band;
            this.ops = ops;
            this.types = types;
            this.consumers = consumers;
            this.blank = blank;
        }

        /** True if [other] draws exactly what this does: the same vertices, of the same render types. */
        boolean sameAs(Frozen other) {
            if (types.length != other.types.length || ops.length != other.ops.length) return false;
            for (int i = 0; i < types.length; i++) if (types[i] != other.types[i]) return false;
            // Positions and normals are taken back from the camera's frame, so they differ by rounding between two
            // recordings of the same thing: compared within SAME_TOLERANCE, everything else exactly.
            int[] a = ops, b = other.ops;
            for (int i = 0; i < a.length; ) {
                if (a[i] != b[i]) return false;
                int len = switch (a[i]) {
                    case GET -> 2;
                    case COLOR -> 3;
                    case UV, UV1, UV2 -> 4;
                    case VERTEX, NORMAL -> 5;
                    case BULK -> 13;
                    default -> throw new IllegalStateException("bad op " + a[i]);
                };
                for (int j = i + 1; j < i + len; j++) {
                    boolean fuzzy = switch (a[i]) {
                        case VERTEX, NORMAL -> j >= i + 2;
                        case BULK -> j >= i + 2 && j <= i + 4 || j >= i + 10;
                        default -> false;
                    };
                    if (fuzzy ? Math.abs(f(a[j]) - f(b[j])) > SAME_TOLERANCE : a[j] != b[j]) return false;
                }
                i += len;
            }
            return true;
        }

        /** Replaces the light the recording was made with by [newLight] where a vertex used it; its section merges again. */
        void relight(int newLight) {
            int oldU = light & 0xFFFF, oldV = light >>> 16 & 0xFFFF;
            int[] o = ops;
            for (int i = 0; i < o.length; ) {
                switch (o[i]) {
                    case GET -> i += 2;
                    case COLOR -> i += 3;
                    case UV, UV1 -> i += 4;
                    case UV2 -> {
                        if (o[i + 2] == oldU && o[i + 3] == oldV) {
                            o[i + 2] = newLight & 0xFFFF;
                            o[i + 3] = newLight >>> 16 & 0xFFFF;
                        }
                        i += 4;
                    }
                    case BULK -> {
                        if (o[i + 9] == light) o[i + 9] = newLight;
                        i += 13;
                    }
                    default -> i += 5; // VERTEX, NORMAL
                }
            }
            light = newLight;
            if (section != null) section.relit = true;
        }

        void replay(PoseStack.Pose pose, MultiBufferSource buffers) {
            Matrix4f m = pose.pose();
            Matrix3f n = pose.normal();
            float m00 = m.m00(), m01 = m.m01(), m02 = m.m02(), m10 = m.m10(), m11 = m.m11(), m12 = m.m12();
            float m20 = m.m20(), m21 = m.m21(), m22 = m.m22(), m30 = m.m30(), m31 = m.m31(), m32 = m.m32();
            float n00 = n.m00(), n01 = n.m01(), n02 = n.m02(), n10 = n.m10(), n11 = n.m11(), n12 = n.m12();
            float n20 = n.m20(), n21 = n.m21(), n22 = n.m22();
            VertexConsumer[] out = new VertexConsumer[consumers];
            int got = 0;
            int[] o = ops;
            for (int i = 0; i < o.length; ) {
                switch (o[i]) {
                    case GET -> {
                        out[got++] = buffers.getBuffer(types[o[i + 1]]);
                        i += 2;
                    }
                    case VERTEX -> {
                        float x = f(o[i + 2]), y = f(o[i + 3]), z = f(o[i + 4]);
                        out[o[i + 1]].addVertex(m00 * x + m10 * y + m20 * z + m30, m01 * x + m11 * y + m21 * z + m31, m02 * x + m12 * y + m22 * z + m32);
                        i += 5;
                    }
                    case COLOR -> {
                        int c = o[i + 2];
                        out[o[i + 1]].setColor(c >> 16 & 255, c >> 8 & 255, c & 255, c >>> 24);
                        i += 3;
                    }
                    case UV -> {
                        out[o[i + 1]].setUv(f(o[i + 2]), f(o[i + 3]));
                        i += 4;
                    }
                    case UV1 -> {
                        out[o[i + 1]].setUv1(o[i + 2], o[i + 3]);
                        i += 4;
                    }
                    case UV2 -> {
                        out[o[i + 1]].setUv2(o[i + 2], o[i + 3]);
                        i += 4;
                    }
                    case NORMAL -> {
                        float x = f(o[i + 2]), y = f(o[i + 3]), z = f(o[i + 4]);
                        float nx = n00 * x + n10 * y + n20 * z, ny = n01 * x + n11 * y + n21 * z, nz = n02 * x + n12 * y + n22 * z;
                        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                        if (len > 0) {
                            nx /= len;
                            ny /= len;
                            nz /= len;
                        }
                        out[o[i + 1]].setNormal(nx, ny, nz);
                        i += 5;
                    }
                    case BULK -> {
                        float x = f(o[i + 2]), y = f(o[i + 3]), z = f(o[i + 4]);
                        float a = f(o[i + 10]), b = f(o[i + 11]), c = f(o[i + 12]);
                        float nx = n00 * a + n10 * b + n20 * c, ny = n01 * a + n11 * b + n21 * c, nz = n02 * a + n12 * b + n22 * c;
                        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                        if (len > 0) {
                            nx /= len;
                            ny /= len;
                            nz /= len;
                        }
                        out[o[i + 1]].addVertex(m00 * x + m10 * y + m20 * z + m30, m01 * x + m11 * y + m21 * z + m31, m02 * x + m12 * y + m22 * z + m32,
                            o[i + 5], f(o[i + 6]), f(o[i + 7]), o[i + 8], o[i + 9], nx, ny, nz);
                        i += 13;
                    }
                    default -> throw new IllegalStateException("bad op " + o[i]);
                }
            }
        }
    }

    private static float f(int bits) {
        return Float.intBitsToFloat(bits);
    }

    private static int b(float f) {
        return Float.floatToRawIntBits(f);
    }

    /** The buffer source given to a recorded renderer: hands out the real buffers, wrapped to keep a copy. */
    private static final class Recorder implements MultiBufferSource {
        final MultiBufferSource real;
        final IntArrayList ops = new IntArrayList();
        final List<RenderType> types = new ArrayList<>();
        final Matrix4f toLocal;
        final Matrix3f normalToLocal;
        int consumers;
        boolean unusable;

        Recorder(MultiBufferSource real, PoseStack.Pose pose) {
            this.real = real;
            toLocal = new Matrix4f(pose.pose()).invert();
            normalToLocal = new Matrix3f(pose.normal()).invert();
            if (!toLocal.isFinite() || !normalToLocal.isFinite()) unusable = true;
        }

        @Override
        public VertexConsumer getBuffer(RenderType type) {
            VertexConsumer consumer = real.getBuffer(type);
            int t = -1;
            for (int i = 0; i < types.size(); i++) if (types.get(i) == type) t = i;
            if (t < 0) {
                t = types.size();
                types.add(type);
            }
            ops.add(GET);
            ops.add(t);
            return new Copying(consumer, consumers++);
        }

        Frozen finish(BlockEntity be, BlockState state, int light, int band) {
            boolean drew = false;
            for (int i = 0; i < ops.size(); ) {
                int op = ops.getInt(i);
                if (op == VERTEX || op == BULK) {
                    drew = true;
                    break;
                }
                i += switch (op) {
                    case GET -> 2;
                    case COLOR -> 3;
                    case UV, UV1, UV2 -> 4;
                    default -> 5;
                };
            }
            if (unusable || !drew || ops.size() > MAX_INTS) {
                return new Frozen(be, state, light, band, new int[0], new RenderType[0], 0, !unusable && !drew);
            }
            return new Frozen(be, state, light, band, ops.toIntArray(), types.toArray(RenderType[]::new), consumers, false);
        }

        /** One buffer handed out: writes go to the real buffer and into the recording, positions made block-relative. */
        private final class Copying implements VertexConsumer {
            final VertexConsumer to;
            final int index;

            Copying(VertexConsumer to, int index) {
                this.to = to;
                this.index = index;
            }

            @Override
            public VertexConsumer addVertex(float x, float y, float z) {
                to.addVertex(x, y, z);
                Matrix4f m = toLocal;
                ops.add(VERTEX);
                ops.add(index);
                ops.add(b(m.m00() * x + m.m10() * y + m.m20() * z + m.m30()));
                ops.add(b(m.m01() * x + m.m11() * y + m.m21() * z + m.m31()));
                ops.add(b(m.m02() * x + m.m12() * y + m.m22() * z + m.m32()));
                return this;
            }

            @Override
            public VertexConsumer setColor(int r, int g, int b, int a) {
                to.setColor(r, g, b, a);
                ops.add(COLOR);
                ops.add(index);
                ops.add((a & 255) << 24 | (r & 255) << 16 | (g & 255) << 8 | b & 255);
                return this;
            }

            @Override
            public VertexConsumer setUv(float u, float v) {
                to.setUv(u, v);
                ops.add(UV);
                ops.add(index);
                ops.add(b(u));
                ops.add(b(v));
                return this;
            }

            @Override
            public VertexConsumer setUv1(int u, int v) {
                to.setUv1(u, v);
                ops.add(UV1);
                ops.add(index);
                ops.add(u);
                ops.add(v);
                return this;
            }

            @Override
            public VertexConsumer setUv2(int u, int v) {
                to.setUv2(u, v);
                ops.add(UV2);
                ops.add(index);
                ops.add(u);
                ops.add(v);
                return this;
            }

            @Override
            public VertexConsumer setNormal(float x, float y, float z) {
                to.setNormal(x, y, z);
                Matrix3f n = normalToLocal;
                ops.add(NORMAL);
                ops.add(index);
                ops.add(b(n.m00() * x + n.m10() * y + n.m20() * z));
                ops.add(b(n.m01() * x + n.m11() * y + n.m21() * z));
                ops.add(b(n.m02() * x + n.m12() * y + n.m22() * z));
                return this;
            }

            @Override
            public void addVertex(float x, float y, float z, int color, float u, float v, int overlay, int light, float nx, float ny, float nz) {
                to.addVertex(x, y, z, color, u, v, overlay, light, nx, ny, nz);
                Matrix4f m = toLocal;
                Matrix3f n = normalToLocal;
                ops.add(BULK);
                ops.add(index);
                ops.add(b(m.m00() * x + m.m10() * y + m.m20() * z + m.m30()));
                ops.add(b(m.m01() * x + m.m11() * y + m.m21() * z + m.m31()));
                ops.add(b(m.m02() * x + m.m12() * y + m.m22() * z + m.m32()));
                ops.add(color);
                ops.add(b(u));
                ops.add(b(v));
                ops.add(overlay);
                ops.add(light);
                ops.add(b(n.m00() * nx + n.m10() * ny + n.m20() * nz));
                ops.add(b(n.m01() * nx + n.m11() * ny + n.m21() * nz));
                ops.add(b(n.m02() * nx + n.m12() * ny + n.m22() * nz));
            }

            @Override
            public VertexConsumer misc(VertexFormatElement element, int... rawData) {
                // A format element the recording doesn't know: keep drawing, but don't freeze this object.
                unusable = true;
                to.misc(element, rawData);
                return this;
            }
        }
    }
}
