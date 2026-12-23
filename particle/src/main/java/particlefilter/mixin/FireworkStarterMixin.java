package particlefilter.mixin;

//? if >1.20.1
import it.unimi.dsi.fastutil.ints.IntList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.FireworkParticles;
import net.minecraft.client.particle.Particle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;
import particlefilter.filter.StandInParticle;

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

    /**
     * The flash: a hidden one is replaced by a stand-in, so the rest of the tick runs as usual. The call that colors it
     * isn't redirected, which would be shorter: only one mod can redirect a call, and Sodium Extra redirects that one
     * and requires it, so with both mods the game would crash at the first firework.
     */
    @ModifyVariable(method = "tick", at = @At("STORE"), ordinal = 0, require = 0)
    private Particle particlefilter$standInForHiddenFlash(Particle flash) {
        return flash == null ? new StandInParticle(Minecraft.getInstance().level) : flash;
    }
}
