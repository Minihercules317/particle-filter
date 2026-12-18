package particlefilter.api;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.client.KeyMapping;
import net.minecraft.commands.CommandSourceStack;

import java.util.function.Consumer;

/**
 * What filter modules add to the shared parts: keybinds, work done every client tick, client commands, menu pages,
 * settings switches, guide sections and the kinds of entries the menu lists. Each list keeps the order things were
 * added in. The loader reads them when the game asks (keys, commands, ticks), the menu each time it opens.
 */
public final class ModuleRegistries {

    /** Keybinds, shown in Controls in this order. */
    public static final Registry<KeyMapping> KEYS = new Registry<>();
    /** Run at the end of every client tick, in this order. */
    public static final Registry<Runnable> TICK = new Registry<>();
    /** Each registers its commands when the game asks for client commands. */
    public static final Registry<Consumer<CommandDispatcher<CommandSourceStack>>> COMMANDS = new Registry<>();
    /** The menu's pages, in sidebar order. The first is shown when no other page is asked for or remembered. */
    public static final Registry<MenuPage> PAGES = new Registry<>();
    /** Switches on the settings screen, top to bottom. */
    public static final Registry<SettingSwitch> SETTINGS = new Registry<>();
    /**
     * Sections of the quick start guide, numbered in this order: each a language key with a ".title" and a ".body"
     * under it.
     */
    public static final Registry<String> GUIDE = new Registry<>();
    /** The kinds of entries the menu lists, in this order. */
    public static final Registry<KindMenu> KINDS = new Registry<>();

    private ModuleRegistries() {}

    /** Runs the tick work. */
    public static void tick() {
        for (Runnable action : TICK.all()) action.run();
    }

    public static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        for (Consumer<CommandDispatcher<CommandSourceStack>> commands : COMMANDS.all()) commands.accept(dispatcher);
    }
}
