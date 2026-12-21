package filtercore.loader;

//? if forge {
/*import filtercore.FilterCore;
import filtercore.api.ModuleRegistries;
import filtercore.gui.ModNames;
import filtercore.render.ZoneRenderer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TagsUpdatedEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.IExtensionPoint;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.network.NetworkConstants;

/^*
 * Forge entry point of Filter Core. Forge loads it on servers too, where it only declares that servers don't need the
 * mod. Forge builds every mod at once, so filter modules may add their entries before or after this runs: the
 * registries are read only when the game asks.
 ^/
@Mod(FilterCore.MOD_ID)
public final class ForgeEntry {

    public ForgeEntry() {
        ModLoadingContext.get().registerExtensionPoint(IExtensionPoint.DisplayTest.class,
            () -> new IExtensionPoint.DisplayTest(() -> NetworkConstants.IGNORESERVERONLY, (version, fromServer) -> true));
        if (FMLEnvironment.dist == Dist.CLIENT) Client.init(FMLJavaModLoadingContext.get().getModEventBus());
    }

    /^* Separate class, so a dedicated server never loads the client classes it refers to. ^/
    private static final class Client {
        static void init(IEventBus modBus) {
            ModNames.install(namespace -> ModList.get().getModContainerById(namespace).map(mod -> mod.getModInfo().getDisplayName()));
            FilterCore.init(FMLPaths.CONFIGDIR.get());
            modBus.addListener(EventPriority.NORMAL, false, RegisterKeyMappingsEvent.class,
                event -> ModuleRegistries.KEYS.all().forEach(event::register));
            MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, TickEvent.ClientTickEvent.class, event -> {
                if (event.phase == TickEvent.Phase.END) ModuleRegistries.tick();
            });
            MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RegisterClientCommandsEvent.class,
                event -> ModuleRegistries.registerCommands(event.getDispatcher()));
            // Fired on the server's thread too, for its own copy; the client's comes with the packet, on the client thread.
            MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, TagsUpdatedEvent.class, event -> {
                if (event.getUpdateCause() == TagsUpdatedEvent.UpdateCause.CLIENT_PACKET_RECEIVED) FilterCore.tagsChanged();
            });
            MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RenderLevelStageEvent.class, event -> {
                if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) ZoneRenderer.render(event.getPoseStack(), event.getCamera());
            });
            ModLoadingContext.get().registerExtensionPoint(ConfigScreenHandler.ConfigScreenFactory.class,
                () -> new ConfigScreenHandler.ConfigScreenFactory((mc, parent) -> FilterCore.configScreen(parent)));
        }
    }
}
*///?}
