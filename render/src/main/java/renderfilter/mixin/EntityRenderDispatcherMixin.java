package renderfilter.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import renderfilter.RenderFilter;
import renderfilter.RenderProfiler;

/**
 * The vanilla path for entities: every EntityRenderer draw in the world goes through here (the model, fire, shadow and
 * hitbox). Flywheel-visualized entities (Create's contraptions) skip it while a backend is on. Hidden entities are
 * cancelled; the others are timed while the profiler runs.
 */
@Mixin(EntityRenderDispatcher.class)
public abstract class EntityRenderDispatcherMixin {

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private <E extends Entity> void renderfilter$skip(E entity, double x, double y, double z, float yaw, float partialTick,
                                                      PoseStack poseStack, MultiBufferSource bufferSource, int light, CallbackInfo ci) {
        if (RenderFilter.rules().hides(entity)) {
            RenderFilter.entitySkips++;
            RenderProfiler.skipped(entity.getType(), entity, entity.getX(), entity.getY(), entity.getZ());
            ci.cancel();
        } else {
            RenderProfiler.enter(entity.getType(), entity, entity.getX(), entity.getY(), entity.getZ());
        }
    }

    @Inject(method = "render", at = @At("RETURN"))
    private <E extends Entity> void renderfilter$timed(E entity, double x, double y, double z, float yaw, float partialTick,
                                                       PoseStack poseStack, MultiBufferSource bufferSource, int light, CallbackInfo ci) {
        RenderProfiler.exit();
    }
}
