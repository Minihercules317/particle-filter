package particlefilter.loader;

//? if forge {
/*import filtercore.FilterCore;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.fml.IExtensionPoint;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.network.NetworkConstants;
import particlefilter.ParticleFilter;

/^*
 * Forge entry point. Forge loads it on servers too, where it only declares that servers don't need the mod. Forge
 * builds every mod at once, so this may run before or after Filter Core's: the core reads its registries only when
 * the game asks.
 ^/
@Mod(ParticleFilter.MOD_ID)
public final class ForgeEntry {

    public ForgeEntry() {
        ModLoadingContext.get().registerExtensionPoint(IExtensionPoint.DisplayTest.class,
            () -> new IExtensionPoint.DisplayTest(() -> NetworkConstants.IGNORESERVERONLY, (version, fromServer) -> true));
        if (FMLEnvironment.dist == Dist.CLIENT) Client.init();
    }

    /^* Separate class, so a dedicated server never loads the client classes it refers to. ^/
    private static final class Client {
        static void init() {
            ParticleFilter.init();
            // Config in the mod list opens the shared settings, as Filter Core's does.
            ModLoadingContext.get().registerExtensionPoint(ConfigScreenHandler.ConfigScreenFactory.class,
                () -> new ConfigScreenHandler.ConfigScreenFactory((mc, parent) -> FilterCore.configScreen(parent)));
        }
    }
}
*///?}
