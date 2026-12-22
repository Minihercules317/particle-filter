package renderfilter.mixin;

import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import renderfilter.RenderFreeze;

/**
 * The game rebuilds everything it draws: shaders switched on or off, Flywheel's backend changed, resource packs loaded,
 * a video setting. Frozen copies made before may now be drawn by something else too (Flywheel) or look wrong (other
 * textures), so {@link RenderFreeze} makes them anew.
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {

    @Inject(method = "allChanged", at = @At("HEAD"))
    private void renderfilter$dropFrozenCopies(CallbackInfo ci) {
        RenderFreeze.dropAll();
    }
}
