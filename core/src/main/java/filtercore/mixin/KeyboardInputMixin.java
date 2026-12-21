package filtercore.mixin;

import filtercore.gui.MenuWalking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.KeyboardInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Lets the player walk while a Filter Core screen is open ({@link MenuWalking}). The loaders report every movement
 * key as released while a screen is open, so this reads the keys directly instead, the same way vanilla turns them
 * into movement. It runs at the end of the tick and only overwrites the movement it read, so other mods' changes to
 * the tick still run. Sprinting isn't handled, so it needs the menu closed.
 */
@Mixin(KeyboardInput.class)
public abstract class KeyboardInputMixin {

    @Inject(method = "tick(ZF)V", at = @At("TAIL"))
    private void filtercore$walkInMenu(boolean sneaking, float sneakFactor, CallbackInfo ci) {
        if (!MenuWalking.active()) return;
        Options options = Minecraft.getInstance().options;
        Input input = (Input) (Object) this;
        input.up = MenuWalking.isHeld(options.keyUp);
        input.down = MenuWalking.isHeld(options.keyDown);
        input.left = MenuWalking.isHeld(options.keyLeft);
        input.right = MenuWalking.isHeld(options.keyRight);
        input.forwardImpulse = filtercore$impulse(input.up, input.down);
        input.leftImpulse = filtercore$impulse(input.left, input.right);
        input.jumping = MenuWalking.isHeld(options.keyJump);
        input.shiftKeyDown = MenuWalking.isHeld(options.keyShift);
        if (sneaking) {
            input.leftImpulse *= sneakFactor;
            input.forwardImpulse *= sneakFactor;
        }
    }

    @Unique
    private static float filtercore$impulse(boolean positive, boolean negative) {
        return positive == negative ? 0 : positive ? 1 : -1;
    }
}
