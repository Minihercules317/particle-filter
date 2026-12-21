package pftest.mixin;

import net.minecraft.client.player.KeyboardInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import pftest.TestHooks;

/** Stands in for another mod hooking the end of the movement tick (auto-walk, controllers): counts it reaching there. */
@Mixin(KeyboardInput.class)
public abstract class MovementHookMixin {

    @Inject(method = "tick(ZF)V", at = @At("TAIL"), remap = false)
    private void pftest$count(boolean sneaking, float sneakFactor, CallbackInfo ci) {
        TestHooks.movementTicksEnded++;
    }
}
