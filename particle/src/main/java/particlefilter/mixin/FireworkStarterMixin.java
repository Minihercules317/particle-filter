package particlefilter.mixin;

//? if >1.20.1
import it.unimi.dsi.fastutil.ints.IntList;
import net.minecraft.client.particle.FireworkParticles;
import net.minecraft.client.particle.Particle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;

/**
 * Lets a firework explode while its particles are hidden. The game's code for it sets up each particle right after
 * asking the engine for it, without checking that it got one, so a hidden one (never created) would crash the game.
 * Neither hook is required: where another mod changed this code so that one doesn't fit, fireworks stay as they are.
 */
@Mixin(FireworkParticles.Starter.class)
public abstract class FireworkStarterMixin {

    /** The sparks: from the first thing set on a spark, the rest of the method only sets it up. */
    @Inject(method = "createParticle", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/particle/FireworkParticles$SparkParticle;setTrail(Z)V"), locals = LocalCapture.CAPTURE_FAILSOFT, cancellable = true, require = 0)
    //? if >1.20.1 {
    private void particlefilter$skipHiddenSpark(double x, double y, double z, double xSpeed, double ySpeed, double zSpeed, IntList colors, IntList fadeColors, boolean trail, boolean twinkle, CallbackInfo ci, @Coerce Particle spark) {
    //?} else {
    /*private void particlefilter$skipHiddenSpark(double x, double y, double z, double xSpeed, double ySpeed, double zSpeed, int[] colors, int[] fadeColors, boolean trail, boolean twinkle, CallbackInfo ci, @Coerce Particle spark) {
    *///?}
        if (spark == null) ci.cancel();
    }

    /** The flash: the rest of the tick still ages the firework and ends it, so only the coloring is skipped. */
    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/particle/Particle;setColor(FFF)V"), require = 0)
    private void particlefilter$colorFlash(Particle flash, float red, float green, float blue) {
        if (flash != null) flash.setColor(red, green, blue);
    }
}
