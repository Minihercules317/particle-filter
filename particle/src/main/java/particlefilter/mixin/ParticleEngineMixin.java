package particlefilter.mixin;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import particlefilter.filter.FilterRules;
import particlefilter.filter.ParticleKey;
import particlefilter.filter.SpawnContext;
import particlefilter.filter.SpawnObservers;

/**
 * All filtering happens at the particle engine, which every particle passes through however a mod spawns it:
 * - createParticle: typed particles (by particle type id, with the block for block-dust particles)
 * - add: particles a mod constructs itself without a type (by class name)
 * - destroy / crack: block breaking and mining particles, skipped entirely when everything from the block is hidden
 * - addBlockHitEffects: the loader's call around crack, where a mod may draw its block's mining particles itself instead
 * Particles made from a block (block dust, and whatever destroy or crack adds) are named with their block too
 * ({@link ParticleKey}), so rules and scans can tell one block's apart from another's. What a call is in the middle
 * of, for the particles it adds, is kept in {@link SpawnContext}.
 *
 * <p>The hooks that set it come after every other hook at the call's head (HEAD, shifted AFTER). Another mod may cancel
 * the call there to hide particles itself; after ours, that would skip the return, where the context is cleared.
 */
@Mixin(ParticleEngine.class)
public abstract class ParticleEngineMixin {

    @Shadow
    protected ClientLevel level;

    @Unique
    private static String particlefilter$blockId(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
    }

    @Inject(method = "createParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)Lnet/minecraft/client/particle/Particle;", at = @At(value = "HEAD", shift = At.Shift.AFTER), cancellable = true)
    private void particlefilter$filterTyped(ParticleOptions options, double x, double y, double z, double xSpeed, double ySpeed, double zSpeed, CallbackInfoReturnable<Particle> cir) {
        boolean rules = FilterRules.hasParticleRules();
        boolean observed = SpawnObservers.anyObserving();
        if (rules || observed) {
            ResourceLocation id = BuiltInRegistries.PARTICLE_TYPE.getKey(options.getType());
            String particle = id == null ? options.getType().toString() : id.toString();
            String key = options instanceof BlockParticleOption block ? ParticleKey.withBlock(particle, particlefilter$blockId(block.getState())) : particle;
            boolean hidden = rules && FilterRules.isParticleHidden(particle, key, x, y, z);
            // Observed even when hidden, so scans can list hidden particles too.
            if (observed) SpawnObservers.spawned(key, true, x, y, z, hidden);
            if (hidden) {
                cir.setReturnValue(null);
                return;
            }
        }
        SpawnContext.startTyped();
    }

    @Inject(method = "createParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)Lnet/minecraft/client/particle/Particle;", at = @At("RETURN"))
    private void particlefilter$endTyped(ParticleOptions options, double x, double y, double z, double xSpeed, double ySpeed, double zSpeed, CallbackInfoReturnable<Particle> cir) {
        SpawnContext.endTyped();
    }

    @Inject(method = "add(Lnet/minecraft/client/particle/Particle;)V", at = @At("HEAD"), cancellable = true)
    private void particlefilter$filterUntyped(Particle particle, CallbackInfo ci) {
        if (SpawnContext.inTyped()) return;
        boolean rules = FilterRules.hasParticleRules();
        boolean observed = SpawnObservers.anyObserving();
        if (!rules && !observed) return;
        Vec3 pos = particle.getBoundingBox().getCenter();
        String className = particle.getClass().getName();
        String breaking = SpawnContext.breakingBlock();
        String key = breaking == null ? className : ParticleKey.withBlock(className, breaking);
        boolean hidden = rules && FilterRules.isParticleHidden(className, key, pos.x, pos.y, pos.z);
        if (observed) SpawnObservers.spawned(key, false, pos.x, pos.y, pos.z, hidden);
        if (hidden) ci.cancel();
    }

    @Inject(method = "destroy(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V", at = @At(value = "HEAD", shift = At.Shift.AFTER), cancellable = true)
    private void particlefilter$filterBreaking(BlockPos pos, BlockState state, CallbackInfo ci) {
        particlefilter$startBreaking(state, ci);
    }

    @Inject(method = "destroy(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V", at = @At("RETURN"))
    private void particlefilter$endBreaking(BlockPos pos, BlockState state, CallbackInfo ci) {
        SpawnContext.endBreaking();
    }

    @Inject(method = "crack(Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)V", at = @At(value = "HEAD", shift = At.Shift.AFTER), cancellable = true)
    private void particlefilter$filterMining(BlockPos pos, Direction side, CallbackInfo ci) {
        if (level == null) return;
        particlefilter$startBreaking(level.getBlockState(pos), ci);
    }

    /**
     * The loader's method, so its name isn't remapped; it calls crack unless the block's mod draws the particles itself.
     * Not required: on a loader version without it, only those mods' mining particles go without their block's name.
     */
    @Inject(method = "addBlockHitEffects", at = @At(value = "HEAD", shift = At.Shift.AFTER), cancellable = true, remap = false, require = 0)
    private void particlefilter$filterHitEffects(BlockPos pos, BlockHitResult target, CallbackInfo ci) {
        if (level == null) return;
        particlefilter$startBreaking(level.getBlockState(pos), ci);
    }

    @Inject(method = "addBlockHitEffects", at = @At("RETURN"), remap = false, require = 0)
    private void particlefilter$endHitEffects(BlockPos pos, BlockHitResult target, CallbackInfo ci) {
        SpawnContext.endBreaking();
    }

    /**
     * Skips breaking or mining particles entirely when the rules hide everything made from the block everywhere,
     * unless an observer (a running scan) wants them; otherwise names the block for the particles added meanwhile.
     * With no rules and nothing observing, the particles added go unnamed and unchecked, so neither is needed.
     */
    @Unique
    private static void particlefilter$startBreaking(BlockState state, CallbackInfo ci) {
        boolean observed = SpawnObservers.anyObserving();
        if (!observed && !FilterRules.hasParticleRules()) return;
        String block = particlefilter$blockId(state);
        if (!observed && FilterRules.hidesEverythingFrom(block)) ci.cancel();
        else SpawnContext.startBreaking(block);
    }

    @Inject(method = "crack(Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)V", at = @At("RETURN"))
    private void particlefilter$endMining(BlockPos pos, Direction side, CallbackInfo ci) {
        SpawnContext.endBreaking();
    }
}
