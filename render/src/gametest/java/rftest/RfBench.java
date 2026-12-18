package rftest;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Entry point of the bench: starts {@link Bench} on its own thread once the game is up. */
@Mod(value = "rfbench", dist = Dist.CLIENT)
public final class RfBench {

    public RfBench() {
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, event -> Game.onTick());
        Bench.start();
    }
}
