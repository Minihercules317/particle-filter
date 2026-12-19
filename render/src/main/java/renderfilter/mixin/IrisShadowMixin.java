package renderfilter.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import renderfilter.RenderFreeze;

/**
 * Iris (optional): after its shadow pass has drawn the block entities, the frozen ones' uploaded copies are drawn into
 * the shadow map too ({@link RenderFreeze}). Without Iris this class's target is never loaded and it does nothing.
 */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.shadows.ShadowRenderingState", remap = false)
public abstract class IrisShadowMixin {

    @Inject(method = "renderBlockEntities", at = @At("RETURN"), require = 0, remap = false)
    private static void renderfilter$frozenShadows(CallbackInfoReturnable<Integer> cir) {
        RenderFreeze.flushShadow(RenderSystem.getModelViewMatrix(), RenderSystem.getProjectionMatrix());
    }
}
