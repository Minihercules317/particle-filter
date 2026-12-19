package renderfilter;

import filtercore.filter.KindRules;
import filtercore.filter.ResolvedRules;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What is hidden, as one immutable snapshot that the render hooks read every frame: the block entity and entity rules,
 * each looked up ahead against every type the game has ({@link ResolvedRules}), so a check is a set lookup.
 *
 * <p>Made from the player's saved rules ({@link #from}, the two kinds' compiled snapshots in Filter Core), or for the
 * bench and {@code /renderfilter} from patterns hidden in every one of a list of boxes ({@link #of}). A block entity
 * counts as in a zone by its block's center, an entity by its position. The camera entity (the player you look
 * through) is never hidden.
 */
public record RenderRules(ResolvedRules<BlockEntityType<?>> blocks, ResolvedRules<EntityType<?>> entities,
                          ResolvedRules<BlockEntityType<?>> frozen) {

    public static final RenderRules NONE = new RenderRules(ResolvedRules.none(), ResolvedRules.none(), ResolvedRules.none());

    /** The saved rules: Filter Core's compiled snapshots of the three kinds, Active rules and Show All applied. */
    public static RenderRules from(KindRules.Snapshot blockRules, KindRules.Snapshot entityRules, KindRules.Snapshot frozenRules) {
        Map<String, BlockEntityType<?>> blockTypes = RenderKinds.blockEntityTypes();
        return new RenderRules(blockRules.resolve(blockTypes), entityRules.resolve(RenderKinds.entityTypes()), frozenRules.resolve(blockTypes));
    }

    /**
     * Test rules: the types [blockPatterns] and [entityPatterns] match, hidden inside each of [zones]. A pattern is a
     * type id ({@code create:water_wheel}), a namespace ({@code create:*}) or {@code *} (every type of that kind).
     */
    public static RenderRules of(Collection<String> blockPatterns, Collection<String> entityPatterns, List<AABB> zones) {
        return of(blockPatterns, entityPatterns, List.of(), zones);
    }

    /** The same, with the block entity types [frozenPatterns] match frozen (drawn from a recording) in the zones. */
    public static RenderRules of(Collection<String> blockPatterns, Collection<String> entityPatterns, Collection<String> frozenPatterns,
                                 List<AABB> zones) {
        Set<BlockEntityType<?>> blockTypes = Set.copyOf(resolve(BuiltInRegistries.BLOCK_ENTITY_TYPE, blockPatterns));
        Set<EntityType<?>> entityTypes = Set.copyOf(resolve(BuiltInRegistries.ENTITY_TYPE, entityPatterns));
        Set<BlockEntityType<?>> frozenTypes = Set.copyOf(resolve(BuiltInRegistries.BLOCK_ENTITY_TYPE, frozenPatterns));
        return new RenderRules(inZones(blockTypes, zones), inZones(entityTypes, zones), inZones(frozenTypes, zones));
    }

    /** The zones are kept even with no types, so {@link #inZone} still answers for them (the bench counts by it). */
    private static <T> ResolvedRules<T> inZones(Set<T> types, List<AABB> zones) {
        List<ResolvedRules.Zone<T>> boxes = new ArrayList<>();
        for (AABB zone : zones) {
            boxes.add(new ResolvedRules.Zone<>((int) Math.floor(zone.minX), (int) Math.floor(zone.minY), (int) Math.floor(zone.minZ),
                (int) Math.ceil(zone.maxX), (int) Math.ceil(zone.maxY), (int) Math.ceil(zone.maxZ), types));
        }
        return new ResolvedRules<>(Set.of(), List.copyOf(boxes));
    }

    /** The registry entries that match any of [patterns]. Unknown ids match nothing. */
    public static <T> Set<T> resolve(Registry<T> registry, Collection<String> patterns) {
        Set<T> out = new HashSet<>();
        for (String pattern : patterns) {
            if (pattern.equals("*")) {
                registry.forEach(out::add);
            } else if (pattern.endsWith(":*")) {
                String namespace = pattern.substring(0, pattern.length() - 2);
                for (ResourceLocation id : registry.keySet()) {
                    if (id.getNamespace().equals(namespace)) out.add(registry.get(id));
                }
            } else {
                ResourceLocation id = ResourceLocation.tryParse(pattern);
                if (id != null) registry.getOptional(id).ifPresent(out::add);
            }
        }
        return out;
    }

    /** True if nothing is hidden anywhere. */
    public boolean isEmpty() {
        return blocks.isEmpty() && entities.isEmpty() && frozen.isEmpty();
    }

    /** Every block entity type hidden somewhere (its Flywheel visualizer is wrapped). */
    public Set<BlockEntityType<?>> blockTypes() {
        return blocks.anywhere();
    }

    /** Every entity type hidden somewhere. */
    public Set<EntityType<?>> entityTypes() {
        return entities.anywhere();
    }

    /** True if [be]'s rendering is suppressed. */
    public boolean hides(BlockEntity be) {
        BlockPos pos = be.getBlockPos();
        return blocks.hides(be.getType(), pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
    }

    /**
     * True if [be] is drawn from a recording instead of by its renderer ({@link RenderFreeze}); prototype, test rules
     * only. Hiding wins over freezing.
     */
    public boolean freezes(BlockEntity be) {
        BlockPos pos = be.getBlockPos();
        return frozen.hides(be.getType(), pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
    }

    /** True if [entity]'s rendering is suppressed. */
    public boolean hides(Entity entity) {
        return entities.hides(entity.getType(), entity.getX(), entity.getY(), entity.getZ()) && entity != Minecraft.getInstance().getCameraEntity();
    }

    /** True if the block at [pos] is in a zone with rules for either kind. */
    public boolean inZone(BlockPos pos) {
        return inZone(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
    }

    public boolean inZone(double x, double y, double z) {
        return blocks.inZone(x, y, z) || entities.inZone(x, y, z);
    }
}
