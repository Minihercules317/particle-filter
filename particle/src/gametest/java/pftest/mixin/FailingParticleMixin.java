package pftest.mixin;

import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import pftest.TestHooks;

/** Stands in for a mod whose particle code throws: the next particle added fails when {@link TestHooks#failNextAdd}. */
@Mixin(ParticleEngine.class)
public abstract class FailingParticleMixin {

    @Inject(method = "add(Lnet/minecraft/client/particle/Particle;)V", at = @At("HEAD"), remap = false)
    private void pftest$fail(Particle particle, CallbackInfo ci) {
        if (!TestHooks.failNextAdd) return;
        TestHooks.failNextAdd = false;
        throw new IllegalStateException("a test's failing particle");
    }
}
