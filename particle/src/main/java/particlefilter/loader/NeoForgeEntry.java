package particlefilter.loader;

//? if neoforge {
import filtercore.FilterCore;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import particlefilter.ParticleFilter;

/**
 * NeoForge entry point; only loaded on the client. Runs after Filter Core's (ordering AFTER in mods.toml), which reads
 * what this adds to its registries.
 */
@Mod(value = ParticleFilter.MOD_ID, dist = Dist.CLIENT)
public final class NeoForgeEntry {

    public NeoForgeEntry(IEventBus modBus, ModContainer container) {
        ParticleFilter.init();
        // Config in the mod list opens the shared settings, as Filter Core's does.
        container.registerExtensionPoint(IConfigScreenFactory.class, (mod, parent) -> FilterCore.configScreen(parent));
    }
}
//?}
