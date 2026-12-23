package pftest.mixin;

import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import pftest.TestHooks;

/**
 * Stands in for another mod that hides particles, such as Sodium Extra: while {@link TestHooks#skipCalls}, it cancels
 * the engine's calls at their start. Its priority puts its hooks after Particle Filter's at the same place.
 */
@Mixin(value = ParticleEngine.class, priority = 1500)
public abstract class SkippedCallsMixin {

    @Inject(method = "createParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)Lnet/minecraft/client/particle/Particle;", at = @At("HEAD"), cancellable = true, remap = false)
    private void pftest$skipCreate(ParticleOptions options, double x, double y, double z, double xSpeed, double ySpeed, double zSpeed, CallbackInfoReturnable<Particle> cir) {
        if (TestHooks.skipCalls) cir.setReturnValue(null);
    }

    @Inject(method = "destroy(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V", at = @At("HEAD"), cancellable = true, remap = false)
    private void pftest$skipDestroy(BlockPos pos, BlockState state, CallbackInfo ci) {
        if (TestHooks.skipCalls) ci.cancel();
    }

    @Inject(method = "crack(Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)V", at = @At("HEAD"), cancellable = true, remap = false)
    private void pftest$skipCrack(BlockPos pos, Direction side, CallbackInfo ci) {
        if (TestHooks.skipCalls) ci.cancel();
    }
}
