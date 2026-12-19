package filtercore.api;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.client.KeyMapping;
import net.minecraft.commands.CommandSourceStack;

import java.util.function.Consumer;

/**
 * What filter modules add to the shared parts: keybinds, work done every client tick, client commands, menu pages,
 * settings switches, guide sections, the kinds of entries the menu lists and what the Scan page records. Each list is sorted by the order given
 * when adding ({@link Registry}). The loader reads them when the game asks (keys, commands, ticks), the menu each time
 * it opens.
 *
 * Mods register in no fixed order, so the core puts its own entries at fixed orders: its pages, settings switches and
 * guide sections at {@link #CORE}, its Scan page at {@link #FIRST} (so it comes first), its tick work at {@link #FIRST}
 * (the world update, then the scan's countdown, before any module's) and {@link #CORE} (saving, commands' screens, its
 * keys). A module's entries go before the core's with a lower order (the default, 0) or after them with a higher one.
 */
public final class ModuleRegistries {

    /** The order of the core's own tick work that runs before every module's: the world update. */
    public static final int FIRST = -100;
    /** The order of the core's own entries: Hidden and Zones pages, settings switches, guide sections, later tick work. */
    public static final int CORE = 100;

    /** Keybinds. Controls lists them by name within their category, whatever the order. */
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
    /** What the Scan page records, one scanner per kind, its results listed in this order. */
    public static final Registry<Scanner> SCANNERS = new Registry<>();

    private ModuleRegistries() {}

    /** Runs the tick work. */
    public static void tick() {
        for (Runnable action : TICK.all()) action.run();
    }

    public static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        for (Consumer<CommandDispatcher<CommandSourceStack>> commands : COMMANDS.all()) commands.accept(dispatcher);
    }
}
