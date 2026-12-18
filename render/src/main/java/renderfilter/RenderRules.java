package renderfilter;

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

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * What is hidden, as one immutable snapshot that the render hooks read every frame (the same shape as Particle
 * Filter's {@code FilterRules}: rules are compiled once when they change, and the hot path only reads).
 *
 * <p>A block entity or entity is hidden when the filter is on, its type matches one of the patterns for its kind, and
 * it lies in one of the zones. A pattern is a type id ({@code create:water_wheel}), a namespace ({@code create:*}) or
 * {@code *} (every type of that kind). Zones are block boxes like Particle Filter's {@code Zone.box()}: [min, max) in
 * block coordinates. The camera entity (the player you look through) is never hidden.
 */
public record RenderRules(boolean enabled, Set<String> blockPatterns, Set<String> entityPatterns, List<AABB> zones,
                          Set<BlockEntityType<?>> blockTypes, Set<EntityType<?>> entityTypes) {

    public static final RenderRules NONE = compile(false, Set.of(), Set.of(), List.of());

    public static RenderRules compile(boolean enabled, Collection<String> blockPatterns, Collection<String> entityPatterns, List<AABB> zones) {
        return new RenderRules(enabled, Set.copyOf(blockPatterns), Set.copyOf(entityPatterns), List.copyOf(zones),
            Set.copyOf(resolve(BuiltInRegistries.BLOCK_ENTITY_TYPE, blockPatterns)), Set.copyOf(resolve(BuiltInRegistries.ENTITY_TYPE, entityPatterns)));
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

    /** True if [be]'s rendering is suppressed. */
    public boolean hides(BlockEntity be) {
        return enabled && !zones.isEmpty() && blockTypes.contains(be.getType()) && inZone(be.getBlockPos());
    }

    /** True if [entity]'s rendering is suppressed. */
    public boolean hides(Entity entity) {
        return enabled && !zones.isEmpty() && entityTypes.contains(entity.getType())
            && inZone(entity.getX(), entity.getY(), entity.getZ()) && entity != Minecraft.getInstance().getCameraEntity();
    }

    public boolean inZone(BlockPos pos) {
        return inZone(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
    }

    public boolean inZone(double x, double y, double z) {
        for (AABB zone : zones) {
            if (zone.contains(x, y, z)) return true;
        }
        return false;
    }
}
