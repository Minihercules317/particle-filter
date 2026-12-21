package filtercore;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.CommandDispatcher;
import filtercore.api.MenuPage;
import filtercore.api.ModuleRegistries;
import filtercore.api.SettingSwitch;
import filtercore.config.FilterMode;
import filtercore.config.CoreConfig;
import filtercore.filter.KindRules;
import filtercore.gui.FilterMenuScreen;
import filtercore.gui.BaseScreen;
import filtercore.gui.SettingsScreen;
import filtercore.gui.page.HiddenPage;
import filtercore.gui.page.ScanPage;
import filtercore.gui.page.ZonesPage;
import filtercore.render.MenuState;
import filtercore.render.ZoneRenderer;
import filtercore.scan.Scan;
import filtercore.scan.ScanSettings;
import filtercore.world.GameWorld;
import filtercore.world.WorldKey;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Path;
import java.util.function.Supplier;

/**
 * The core's own client setup: config, the world-change wiring, and the core's keybinds, tick work, menu pages,
 * settings switches and guide sections, added to {@link ModuleRegistries} at the core's fixed orders. Filter modules add
 * theirs from their own setup, which may run before or after this one (Forge builds every mod at once).
 */
public final class FilterCore {

    public static final String MOD_ID = "filtercore";
    /** The command opening the menu: {@code /filter}. */
    public static final String COMMAND = "filter";

    /**
     * Shared with Particle Filter's keys. The core's keys keep their {@code key.particlefilter.*} names, so binds saved
     * in options.txt still apply.
     */
    public static final String KEY_CATEGORY = "key.categories.particlefilter";
    private static final KeyMapping OPEN_MENU = key("open_menu");
    private static final KeyMapping TOGGLE_OUTLINES = key("toggle_outlines");
    private static final KeyMapping CYCLE_MODE = key("cycle_mode");
    private static final KeyMapping SHOW_ALL = key("show_all");

    /** The core's config file, in the game's config folder. */
    private static final String CONFIG_NAME = "filtercore.json";
    /** The file as players find it, for messages. */
    private static final String CONFIG_FILE = "config/" + CONFIG_NAME;

    /** Screens requested by commands open on the next tick; the closing chat screen would otherwise replace them. */
    private static Supplier<Screen> pendingScreen;

    private FilterCore() {}

    public static void init(Path configDir) {
        // On a change of world or dimension, in this order: zones saved under a world's old key move to it, the rules
        // are compiled for the zones there, and the menu forgets its last page (only for another world).
        WorldKey.onChange(CoreConfig::onWorldChange);
        WorldKey.onChange(change -> KindRules.tagsChanged());
        WorldKey.onChange(change -> {
            if (change.worldChanged()) FilterMenuScreen.forgetLastPage();
        });
        // Scan results point at places in one dimension, so a change of world or dimension drops them.
        WorldKey.onChange(change -> Scan.reset());
        CoreConfig.onZoneEditedByHand(Scan::stopFitting);
        ScanSettings.register();
        CoreConfig.onRulesChanged(KindRules::rebuildAll);
        BaseScreen.registerMenuState();
        CoreConfig.setTagSource(KindRules::tags);
        // A save that fails (the file held open by another program, say) is retried; the player hears of it once.
        CoreConfig.onSaveFailed(() -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) mc.player.displayClientMessage(Component.translatable("filtercore.save_failed",
                CONFIG_FILE).withStyle(ChatFormatting.RED), false);
        });
        // The core's own file; on the first start it is read from Particle Filter's, which is left for 1.3.0.
        CoreConfig.load(configDir.resolve(CONFIG_NAME), configDir.resolve("particlefilter.json"));

        // All unbound by default.
        for (KeyMapping key : new KeyMapping[]{OPEN_MENU, TOGGLE_OUTLINES, CYCLE_MODE, SHOW_ALL}) {
            ModuleRegistries.KEYS.add(key);
        }
        // The world update comes before every module's tick work, so they see this tick's world and dimension.
        ModuleRegistries.TICK.add(ModuleRegistries.FIRST, GameWorld::update);
        ModuleRegistries.TICK.add(ModuleRegistries.FIRST, Scan::tick);
        // Changes kept unsaved while a screen was open (a zone name, a slider drag) are written once it is closed.
        ModuleRegistries.TICK.add(ModuleRegistries.CORE, () -> {
            if (!MenuState.isOpen()) CoreConfig.flush();
        });
        ModuleRegistries.TICK.add(ModuleRegistries.CORE, FilterCore::openPendingScreen);
        ModuleRegistries.TICK.add(ModuleRegistries.CORE, FilterCore::handleKeys);
        ModuleRegistries.COMMANDS.add(ModuleRegistries.CORE, FilterCore::registerCommands);
        // First in the sidebar; it lists what the modules' scanners record.
        ModuleRegistries.PAGES.add(ModuleRegistries.FIRST, new MenuPage(ScanPage.ID, "filtercore.tab.scan", ScanPage::new));
        ModuleRegistries.PAGES.add(ModuleRegistries.CORE, new MenuPage(HiddenPage.ID, "filtercore.tab.hidden", HiddenPage::new));
        ModuleRegistries.PAGES.add(ModuleRegistries.CORE, new MenuPage(ZonesPage.ID, "filtercore.tab.zones", ZonesPage::new));
        ModuleRegistries.SETTINGS.add(ModuleRegistries.CORE,
            new SettingSwitch("filtercore.settings.walk", CoreConfig::walkInMenu, CoreConfig::setWalkInMenu));
        ModuleRegistries.SETTINGS.add(ModuleRegistries.CORE,
            new SettingSwitch("filtercore.settings.tracers", CoreConfig::zoneTracers, CoreConfig::setZoneTracers));
        for (String section : new String[]{"filtercore.guide.hidden", "filtercore.guide.zones", "filtercore.guide.rules"}) {
            ModuleRegistries.GUIDE.add(ModuleRegistries.CORE, section);
        }
    }

    /**
     * {@code /filter}, opening the menu (every module's pages), with {@code scan}, {@code hidden} and {@code zones} for
     * a page. The core's, since the menu is: any module alone needs it.
     */
    private static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal(COMMAND)
            .executes(ctx -> openNextTick(() -> new FilterMenuScreen(null, null)))
            .then(Commands.literal("scan").executes(ctx -> openNextTick(FilterCore::scanAndOpen)))
            .then(Commands.literal("hidden").executes(ctx -> openNextTick(() -> new FilterMenuScreen(null, HiddenPage.ID))))
            .then(Commands.literal("zones").executes(ctx -> openNextTick(() -> new FilterMenuScreen(null, ZonesPage.ID)))));
    }

    /**
     * The game's tags changed (joining a world, {@code /reload}): the rules are compiled again, so "#tag" entries
     * answer by the new tags. Called by the loaders on the client thread when the client has them.
     */
    public static void tagsChanged() {
        KindRules.tagsChanged();
    }

    /** Starts a scan at the crosshair and opens the Scan page, which fills in when the scan finishes. */
    public static Screen scanAndOpen() {
        Scan.start();
        return new FilterMenuScreen(null, ScanPage.ID);
    }

    /** The settings opened with Config in the loader's mod list; in a world they also open the menu. */
    public static Screen configScreen(Screen parent) {
        return new SettingsScreen(parent);
    }

    /**
     * Opens [screen] on the next client tick. For commands: the chat screen they were typed in closes after they run
     * and would replace a screen opened at once.
     */
    public static int openNextTick(Supplier<Screen> screen) {
        pendingScreen = screen;
        return 1;
    }

    private static KeyMapping key(String name) {
        return new KeyMapping("key.particlefilter." + name, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, KEY_CATEGORY);
    }

    private static void openPendingScreen() {
        if (pendingScreen != null) {
            Supplier<Screen> screen = pendingScreen;
            pendingScreen = null;
            Minecraft.getInstance().setScreen(screen.get());
        }
    }

    private static void handleKeys() {
        Minecraft mc = Minecraft.getInstance();
        while (OPEN_MENU.consumeClick()) mc.setScreen(new FilterMenuScreen(null, null));
        while (TOGGLE_OUTLINES.consumeClick()) {
            ZoneRenderer.alwaysShow = !ZoneRenderer.alwaysShow;
            if (mc.player != null) mc.player.displayClientMessage(Component.translatable(ZoneRenderer.alwaysShow
                ? "filtercore.outlines.on" : "filtercore.outlines.off"), true);
        }
        updateShowAll(mc);
        while (CYCLE_MODE.consumeClick()) {
            FilterMode mode = CoreConfig.mode().next();
            CoreConfig.setMode(mode);
            if (mc.player != null) mc.player.displayClientMessage(Component.translatable("filtercore.mode.changed",
                Component.translatable(mode.key()).withStyle(ChatFormatting.AQUA)), true);
        }
    }

    /**
     * Pauses every rule while Hold to Show All Particles is held. Opening a screen releases all keys, so this can't
     * stay stuck on. The action bar message is refreshed while held, since it fades after a few seconds.
     */
    private static void updateShowAll(Minecraft mc) {
        boolean held = SHOW_ALL.isDown();
        boolean changed = held != KindRules.isShowingAll();
        KindRules.setShowAll(held);
        if (mc.player == null || mc.level == null) return;
        if (held && (changed || mc.level.getGameTime() % 40 == 0)) {
            mc.player.displayClientMessage(Component.translatable("filtercore.show_all.on").withStyle(ChatFormatting.AQUA), true);
        } else if (changed) {
            mc.player.displayClientMessage(Component.translatable("filtercore.mode.changed",
                Component.translatable(CoreConfig.mode().key()).withStyle(ChatFormatting.AQUA)), true);
        }
    }
}
