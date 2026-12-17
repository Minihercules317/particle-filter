package pftest.mixin;

import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Lets the tests put the mouse somewhere, since the hidden window never gets a real one. */
@Mixin(MouseHandler.class)
public interface MouseHandlerAccess {

    @Accessor(value = "xpos", remap = false)
    void pftest$setX(double x);

    @Accessor(value = "ypos", remap = false)
    void pftest$setY(double y);
}
