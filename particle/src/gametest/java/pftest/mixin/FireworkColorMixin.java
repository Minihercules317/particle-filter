package pftest.mixin;

import net.minecraft.client.particle.FireworkParticles;
import net.minecraft.client.particle.Particle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Stands in for another mod that takes over the coloring of a firework's flash, as Sodium Extra does. Only one mod can
 * redirect a call, and this one is required: were Particle Filter to redirect it too, no firework could be loaded.
 * Unlike Sodium Extra it doesn't check for a missing flash, so it also shows that Particle Filter never leaves one.
 */
@Mixin(FireworkParticles.Starter.class)
public abstract class FireworkColorMixin {

    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/particle/Particle;setColor(FFF)V", remap = false), remap = false)
    private void pftest$colorFlash(Particle flash, float red, float green, float blue) {
        flash.setColor(red, green, blue);
    }
}
