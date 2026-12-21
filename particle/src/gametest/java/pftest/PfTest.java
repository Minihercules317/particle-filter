package pftest;

//? if neoforge {
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.common.NeoForge;
//?} else {
/*import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.common.Mod;
*///?}

/** Entry point of the in-game tests: starts {@link Runner}, which plays them once the title screen shows. */
//? if neoforge {
@Mod(value = "pftest", dist = Dist.CLIENT)
//?} else {
/*@Mod("pftest")
*///?}
public final class PfTest {

    //? if neoforge {
    public PfTest(IEventBus modBus) {
        modBus.addListener(RegisterClientExtensionsEvent.class, event -> event.registerBlock(TestHooks.OWN_HIT_EFFECTS, TestHooks.OWN_EFFECTS_BLOCK));
    //?} else {
    /*public PfTest() {
    *///?}
        //? if neoforge {
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, event -> Game.onTick());
        //?} else {
        /*MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, TickEvent.ClientTickEvent.class, event -> {
            if (event.phase == TickEvent.Phase.END) Game.onTick();
        });
        *///?}
        Runner.start();
    }
}
