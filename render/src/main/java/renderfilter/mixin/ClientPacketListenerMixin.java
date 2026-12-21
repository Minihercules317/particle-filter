package renderfilter.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import renderfilter.RenderFreeze;

/** New data for a block entity from the server (a sign's text, a drawer's items): a frozen copy of it is recorded again. */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {

    @Inject(method = "handleBlockEntityData", at = @At("TAIL"))
    private void renderfilter$dataChanged(ClientboundBlockEntityDataPacket packet, CallbackInfo ci) {
        RenderFreeze.changed(Minecraft.getInstance().level, packet.getPos(), java.util.Objects.hashCode(packet.getTag()));
    }
}
