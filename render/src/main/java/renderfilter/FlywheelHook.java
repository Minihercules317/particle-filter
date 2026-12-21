package renderfilter;

import dev.engine_room.flywheel.api.instance.Instance;
import dev.engine_room.flywheel.api.visual.BlockEntityVisual;
import dev.engine_room.flywheel.api.visual.EntityVisual;
import dev.engine_room.flywheel.api.visualization.BlockEntityVisualizer;
import dev.engine_room.flywheel.api.visualization.EntityVisualizer;
import dev.engine_room.flywheel.api.visualization.VisualizationContext;
import dev.engine_room.flywheel.api.visualization.VisualizationManager;
import dev.engine_room.flywheel.api.visualization.VisualizerRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Consumer;

/**
 * The Flywheel path, for block entities and entities alike. Flywheel makes a visual for a block entity whenever its
 * chunk section is rebuilt or the block entity is (re)loaded, and for an entity when it joins the level. So the hide
 * decision has to be made where the visual is created: each listed type's visualizer is wrapped, and an object inside
 * a zone gets an empty visual (no instances, so nothing is uploaded or drawn) while everything about the object itself
 * stays as it was. When the rules change, only the objects whose answer changed have their visual removed and re-added.
 *
 * <p>Only {@link Flywheel} calls this class, and only when Flywheel is installed.
 *
 * <p>Only listed types are wrapped. Counting visuals for the profiler doesn't need a wrapper: Flywheel makes one visual
 * per loaded object whose type has a visualizer, so counting loaded objects is enough.
 */
public final class FlywheelHook {

    /** Every block entity / entity a wrapped visualizer was asked about, and whether it got the empty visual. */
    private static final Map<BlockEntity, Boolean> SEEN = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Entity, Boolean> SEEN_ENTITIES = Collections.synchronizedMap(new WeakHashMap<>());

    private FlywheelHook() {}

    /**
     * Wraps the visualizer of each listed type that has one and isn't wrapped yet; returns how many it wrapped now.
     * Cheap, so it is called every tick: a type's visualizer may be registered (or replaced) late.
     */
    public static int wrap(RenderRules rules) {
        int wrapped = 0;
        for (BlockEntityType<?> type : rules.blockTypes()) {
            if (wrap(type)) wrapped++;
        }
        for (EntityType<?> type : rules.entityTypes()) {
            if (wrap(type)) wrapped++;
        }
        return wrapped;
    }

    private static <T extends BlockEntity> boolean wrap(BlockEntityType<T> type) {
        BlockEntityVisualizer<? super T> current = VisualizerRegistry.getVisualizer(type);
        if (current == null || current instanceof HidingBlockEntities<?>) return false;
        VisualizerRegistry.setVisualizer(type, new HidingBlockEntities<T>(current));
        RenderFilter.LOGGER.info("Wrapped the Flywheel visualizer of {}", BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(type));
        return true;
    }

    private static <T extends Entity> boolean wrap(EntityType<T> type) {
        EntityVisualizer<? super T> current = VisualizerRegistry.getVisualizer(type);
        if (current == null || current instanceof HidingEntities<?>) return false;
        VisualizerRegistry.setVisualizer(type, new HidingEntities<T>(current));
        RenderFilter.LOGGER.info("Wrapped the Flywheel visualizer of entity {}", BuiltInRegistries.ENTITY_TYPE.getKey(type));
        return true;
    }

    /**
     * For the bench: puts every wrapped type's original visualizer back and forgets what was seen, as if Render Filter
     * had never wrapped them (what happens when Create registers its visualizers after the first wrap attempt).
     */
    public static void unwrapAll() {
        BuiltInRegistries.BLOCK_ENTITY_TYPE.forEach(FlywheelHook::unwrap);
        BuiltInRegistries.ENTITY_TYPE.forEach(FlywheelHook::unwrap);
        SEEN.clear();
        SEEN_ENTITIES.clear();
    }

    private static <T extends BlockEntity> void unwrap(BlockEntityType<T> type) {
        if (VisualizerRegistry.getVisualizer(type) instanceof HidingBlockEntities<?> hiding) {
            @SuppressWarnings("unchecked") BlockEntityVisualizer<? super T> inner = (BlockEntityVisualizer<? super T>) hiding.inner();
            VisualizerRegistry.setVisualizer(type, inner);
        }
    }

    private static <T extends Entity> void unwrap(EntityType<T> type) {
        if (VisualizerRegistry.getVisualizer(type) instanceof HidingEntities<?> hiding) {
            @SuppressWarnings("unchecked") EntityVisualizer<? super T> inner = (EntityVisualizer<? super T>) hiding.inner();
            VisualizerRegistry.setVisualizer(type, inner);
        }
    }

    /** True if Flywheel draws [level]'s visualized objects (its backend is on). */
    static boolean drawing(net.minecraft.world.level.Level level) {
        return VisualizationManager.supportsVisualization(level);
    }

    /** The current backend's id. */
    static String backend() {
        return String.valueOf(dev.engine_room.flywheel.api.backend.Backend.REGISTRY.getId(
            dev.engine_room.flywheel.api.backend.BackendManager.currentBackend()));
    }

    public static boolean visualized(BlockEntityType<?> type) {
        return VisualizerRegistry.getVisualizer(type) != null;
    }

    public static boolean visualized(EntityType<?> type) {
        return VisualizerRegistry.getVisualizer(type) != null;
    }

    /** After a rules change: rebuilds the visuals of the objects whose hidden state changed; returns how many. */
    public static int refresh(RenderRules rules) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        List<BlockEntity> changed = new ArrayList<>();
        List<Entity> changedEntities = new ArrayList<>();
        synchronized (SEEN) {
            SEEN.entrySet().removeIf(e -> e.getKey().isRemoved() || e.getKey().getLevel() != level);
            SEEN.forEach((be, hidden) -> {
                if (rules.hides(be) != hidden) changed.add(be);
            });
            // Hidden block entities whose visual the wrapper never made (it was made before the wrap, or before their
            // type was listed) still have their normal visual. Rules may hide them anywhere, so look through every
            // loaded chunk within view.
            if (level != null && !rules.blockTypes().isEmpty()) {
                Set<BlockEntity> queued = new HashSet<>(changed);
                SectionPos center = SectionPos.of(mc.gameRenderer.getMainCamera().getBlockPosition());
                int range = mc.options.getEffectiveRenderDistance() + 1;
                for (int cx = center.x() - range; cx <= center.x() + range; cx++) {
                    for (int cz = center.z() - range; cz <= center.z() + range; cz++) {
                        LevelChunk chunk = level.getChunkSource().getChunk(cx, cz, false);
                        if (chunk == null) continue;
                        for (BlockEntity be : chunk.getBlockEntities().values()) {
                            if (!SEEN.containsKey(be) && visualized(be.getType()) && rules.hides(be) && queued.add(be)) changed.add(be);
                        }
                    }
                }
            }
        }
        synchronized (SEEN_ENTITIES) {
            SEEN_ENTITIES.entrySet().removeIf(e -> e.getKey().isRemoved() || e.getKey().level() != level);
            SEEN_ENTITIES.forEach((entity, hidden) -> {
                if (rules.hides(entity) != hidden) changedEntities.add(entity);
            });
            if (level != null && !rules.entityTypes().isEmpty()) {
                for (Entity entity : level.entitiesForRendering()) {
                    if (!SEEN_ENTITIES.containsKey(entity) && visualized(entity.getType()) && rules.hides(entity)) changedEntities.add(entity);
                }
            }
        }
        VisualizationManager manager = level == null ? null : VisualizationManager.get(level);
        if (manager == null) return 0; // backend off: the renderer checks apply per frame instead
        for (BlockEntity be : changed) {
            manager.blockEntities().queueRemove(be);
            manager.blockEntities().queueAdd(be);
        }
        for (Entity entity : changedEntities) {
            manager.entities().queueRemove(entity);
            manager.entities().queueAdd(entity);
        }
        return changed.size() + changedEntities.size();
    }

    /** How many block entities currently have the empty visual. */
    public static int hiddenVisuals() {
        synchronized (SEEN) {
            return (int) SEEN.values().stream().filter(b -> b).count();
        }
    }

    /** How many entities currently have the empty visual. */
    public static int hiddenEntityVisuals() {
        synchronized (SEEN_ENTITIES) {
            return (int) SEEN_ENTITIES.values().stream().filter(b -> b).count();
        }
    }

    /** How many objects of [type] currently have the empty visual. */
    public static int hiddenVisuals(Object type) {
        int n = 0;
        synchronized (SEEN) {
            for (var e : SEEN.entrySet()) if (e.getValue() && !e.getKey().isRemoved() && e.getKey().getType() == type) n++;
        }
        synchronized (SEEN_ENTITIES) {
            for (var e : SEEN_ENTITIES.entrySet()) if (e.getValue() && !e.getKey().isRemoved() && e.getKey().getType() == type) n++;
        }
        return n;
    }

    private record HidingBlockEntities<T extends BlockEntity>(BlockEntityVisualizer<? super T> inner) implements BlockEntityVisualizer<T> {

        @Override
        public BlockEntityVisual<? super T> createVisual(VisualizationContext ctx, T be, float partialTick) {
            boolean hide = RenderFilter.rules().hides(be);
            SEEN.put(be, hide);
            return hide ? Empty.INSTANCE : inner.createVisual(ctx, be, partialTick);
        }

        @Override
        public boolean skipVanillaRender(T be) {
            return inner.skipVanillaRender(be);
        }
    }

    private record HidingEntities<T extends Entity>(EntityVisualizer<? super T> inner) implements EntityVisualizer<T> {

        @Override
        public EntityVisual<? super T> createVisual(VisualizationContext ctx, T entity, float partialTick) {
            boolean hide = RenderFilter.rules().hides(entity);
            SEEN_ENTITIES.put(entity, hide);
            return hide ? EmptyEntity.INSTANCE : inner.createVisual(ctx, entity, partialTick);
        }

        @Override
        public boolean skipVanillaRender(T entity) {
            return inner.skipVanillaRender(entity);
        }
    }

    /** A block entity visual with nothing in it. */
    private enum Empty implements BlockEntityVisual<BlockEntity> {
        INSTANCE;

        @Override
        public void collectCrumblingInstances(Consumer<Instance> consumer) {}

        @Override
        public void update(float partialTick) {}

        @Override
        public void delete() {}
    }

    /** An entity visual with nothing in it. */
    private enum EmptyEntity implements EntityVisual<Entity> {
        INSTANCE;

        @Override
        public void update(float partialTick) {}

        @Override
        public void delete() {}
    }
}
