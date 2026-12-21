package filtercore.loader;

//? if neoforge {
import filtercore.FilterCore;
import filtercore.api.ModuleRegistries;
import filtercore.gui.ModNames;
import filtercore.render.ZoneRenderer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.TagsUpdatedEvent;

/**
 * NeoForge entry point of Filter Core; only loaded on the client. Filter modules declare their dependency on the core
 * with ordering AFTER, so NeoForge builds them after this has run.
 */
@Mod(value = FilterCore.MOD_ID, dist = Dist.CLIENT)
public final class NeoForgeEntry {

    public NeoForgeEntry(IEventBus modBus, ModContainer container) {
        ModNames.install(namespace -> ModList.get().getModContainerById(namespace).map(mod -> mod.getModInfo().getDisplayName()));
        FilterCore.init(FMLPaths.CONFIGDIR.get());
        // The registries are read when the game asks, so every module's entries are there by then.
        modBus.addListener(RegisterKeyMappingsEvent.class, event -> ModuleRegistries.KEYS.all().forEach(event::register));
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, event -> ModuleRegistries.tick());
        NeoForge.EVENT_BUS.addListener(RegisterClientCommandsEvent.class, event -> ModuleRegistries.registerCommands(event.getDispatcher()));
        // Fired on the server's thread too, for its own copy; the client's comes with the packet, on the client thread.
        NeoForge.EVENT_BUS.addListener(TagsUpdatedEvent.class, event -> {
            if (event.getUpdateCause() == TagsUpdatedEvent.UpdateCause.CLIENT_PACKET_RECEIVED) FilterCore.tagsChanged();
        });
        NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent.class, event -> {
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) ZoneRenderer.render(event.getPoseStack(), event.getCamera());
        });
        container.registerExtensionPoint(IConfigScreenFactory.class, (mod, parent) -> FilterCore.configScreen(parent));
    }
}
//?}
