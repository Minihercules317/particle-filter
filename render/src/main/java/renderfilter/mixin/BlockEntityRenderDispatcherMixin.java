package renderfilter.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import renderfilter.RenderFilter;
import renderfilter.RenderProfiler;

/**
 * The vanilla path for block entities: every BlockEntityRenderer draw goes through here (chunk block entities and
 * global ones alike, any mod's). Create uses it when Flywheel isn't drawing (backend off, or a shader pack that Flywheel
 * can't draw with). Hidden block entities are cancelled; the others are timed while the profiler runs.
 */
@Mixin(BlockEntityRenderDispatcher.class)
public abstract class BlockEntityRenderDispatcherMixin {

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private <E extends BlockEntity> void renderfilter$skip(E blockEntity, float partialTick, PoseStack poseStack,
                                                           MultiBufferSource bufferSource, CallbackInfo ci) {
        if (RenderFilter.rules().hides(blockEntity)) {
            RenderFilter.rendererSkips++;
            RenderProfiler.skipped(blockEntity.getType());
            ci.cancel();
        } else {
            RenderProfiler.enter(blockEntity.getType());
        }
    }

    @Inject(method = "render", at = @At("RETURN"))
    private <E extends BlockEntity> void renderfilter$timed(E blockEntity, float partialTick, PoseStack poseStack,
                                                            MultiBufferSource bufferSource, CallbackInfo ci) {
        RenderProfiler.exit();
    }
}
