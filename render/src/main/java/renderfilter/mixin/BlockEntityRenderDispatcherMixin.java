package renderfilter.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import renderfilter.RenderFilter;
import renderfilter.RenderFreeze;
import renderfilter.RenderProfiler;

/**
 * The vanilla path for block entities: every BlockEntityRenderer draw goes through here (chunk block entities and
 * global ones alike, any mod's). Create uses it when Flywheel isn't drawing (backend off, or a shader pack that Flywheel
 * can't draw with). Hidden block entities are cancelled, frozen ones drawn from a recording ({@link RenderFreeze}); the
 * others are timed while the profiler runs.
 */
@Mixin(BlockEntityRenderDispatcher.class)
public abstract class BlockEntityRenderDispatcherMixin {

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private <E extends BlockEntity> void renderfilter$skip(E blockEntity, float partialTick, PoseStack poseStack,
                                                           MultiBufferSource bufferSource, CallbackInfo ci) {
        BlockPos pos = blockEntity.getBlockPos();
        double x = pos.getX() + 0.5, y = pos.getY() + 0.5, z = pos.getZ() + 0.5;
        if (RenderFilter.rules().hides(blockEntity)) {
            RenderFilter.rendererSkips++;
            RenderProfiler.skipped(blockEntity.getType(), blockEntity, x, y, z);
            ci.cancel();
        } else if (RenderFilter.rules().freezes(blockEntity)
            && RenderFreeze.render((BlockEntityRenderDispatcher) (Object) this, blockEntity, partialTick, poseStack, bufferSource)) {
            ci.cancel(); // drawn from its recording (timed there), or recorded just now through a nested call
        } else {
            RenderProfiler.enter(blockEntity.getType(), blockEntity, x, y, z);
        }
    }

    @Inject(method = "render", at = @At("RETURN"))
    private <E extends BlockEntity> void renderfilter$timed(E blockEntity, float partialTick, PoseStack poseStack,
                                                            MultiBufferSource bufferSource, CallbackInfo ci) {
        RenderProfiler.exit();
    }
}
