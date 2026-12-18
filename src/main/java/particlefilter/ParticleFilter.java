package particlefilter;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.CommandDispatcher;
import filtercore.api.MenuPage;
import filtercore.api.ModuleRegistries;
import filtercore.api.SettingSwitch;
import filtercore.config.FilterMode;
import filtercore.config.PfConfig;
import filtercore.filter.KindRules;
import filtercore.gui.ParticleFilterScreen;
import filtercore.gui.PfScreen;
import filtercore.gui.SettingsScreen;
import filtercore.gui.page.HiddenPage;
import filtercore.gui.page.ZonesPage;
import filtercore.render.MenuState;
import filtercore.render.ZoneRenderer;
import filtercore.world.GameWorld;
import filtercore.world.WorldKey;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.BlockState;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import particlefilter.filter.FilterRules;
import particlefilter.filter.ParticlePattern;
import particlefilter.filter.SpawnObservers;
import particlefilter.gui.ParticleKindMenu;
import particlefilter.gui.page.ScanPage;
import particlefilter.scan.ParticleScan;
import particlefilter.scan.ScanSettings;

import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Client-only setup: config, and the keybinds, per-tick work, commands, menu pages, settings and guide sections it
 * adds to {@link ModuleRegistries}. The loader entry points in {@code particlefilter.loader} run those registries from
 * each mod loader's events.
 */
public final class ParticleFilter {

    public static final String MOD_ID = "particlefilter";
    public static final String COMMAND = "particles";
    public static final Logger LOGGER = LoggerFactory.getLogger("Particle Filter");

    private static final String CATEGORY = "key.categories.particlefilter";
    private static final KeyMapping OPEN_MENU = key("open_menu");
    private static final KeyMapping SCAN = key("scan");
    private static final KeyMapping TOGGLE_BLOCK = key("toggle_block");
    private static final KeyMapping TOGGLE_OUTLINES = key("toggle_outlines");
    private static final KeyMapping CYCLE_MODE = key("cycle_mode");
    private static final KeyMapping SHOW_ALL = key("show_all");

    /** Screens requested by commands open on the next tick; the closing chat screen would otherwise replace them. */
    private static Supplier<Screen> pendingScreen;

    private ParticleFilter() {}

    public static void init(Path configDir) {
        // On a change of world or dimension, in this order: zones saved under a world's old key move to it, the rules
        // are compiled for the zones there, the menu forgets its last page (only for another world), and scan results,
        // which point at places in one dimension, are dropped.
        WorldKey.onChange(PfConfig::onWorldChange);
        WorldKey.onChange(change -> KindRules.rebuildAll());
        WorldKey.onChange(change -> {
            if (change.worldChanged()) ParticleFilterScreen.forgetLastPage();
        });
        WorldKey.onChange(change -> ParticleScan.reset());
        PfConfig.onRulesChanged(KindRules::rebuildAll);
        // The particle kind's rules exist from here on, compiled with every other kind's; made here rather than on
        // first use, which can be on a thread where mods spawn particles.
        KindRules.of(ParticlePattern.KIND);
        SpawnObservers.add(ParticleScan.observer());
        PfConfig.onZoneEditedByHand(ParticleScan::stopFitting);
        ModuleRegistries.KINDS.add(ParticleKindMenu.INSTANCE);
        PfScreen.registerMenuState();
        PfConfig.setTagSource(FilterRules::tags);
        ScanSettings.register();
        PfConfig.load(configDir.resolve("particlefilter.json"));

        // All unbound by default.
        for (KeyMapping key : new KeyMapping[]{OPEN_MENU, SCAN, TOGGLE_BLOCK, TOGGLE_OUTLINES, CYCLE_MODE, SHOW_ALL}) {
            ModuleRegistries.KEYS.add(key);
        }
        ModuleRegistries.TICK.add(GameWorld::update);
        ModuleRegistries.TICK.add(ParticleScan::tick);
        // Changes kept unsaved while a screen was open (a zone name, a slider drag) are written once it is closed.
        ModuleRegistries.TICK.add(() -> {
            if (!MenuState.isOpen()) PfConfig.flush();
        });
        ModuleRegistries.TICK.add(ParticleFilter::openPendingScreen);
        ModuleRegistries.TICK.add(ParticleFilter::handleKeys);
        ModuleRegistries.COMMANDS.add(ParticleFilter::registerCommands);
        ModuleRegistries.PAGES.add(new MenuPage(ScanPage.ID, "particlefilter.tab.scan", ScanPage::new));
        ModuleRegistries.PAGES.add(new MenuPage(HiddenPage.ID, "filtercore.tab.hidden", HiddenPage::new));
        ModuleRegistries.PAGES.add(new MenuPage(ZonesPage.ID, "filtercore.tab.zones", ZonesPage::new));
        ModuleRegistries.SETTINGS.add(new SettingSwitch("filtercore.settings.walk", PfConfig::walkInMenu, PfConfig::setWalkInMenu));
        ModuleRegistries.SETTINGS.add(new SettingSwitch("filtercore.settings.tracers", PfConfig::zoneTracers, PfConfig::setZoneTracers));
        for (String section : new String[]{"particlefilter.guide.scan", "particlefilter.guide.hide", "filtercore.guide.hidden",
            "filtercore.guide.zones", "filtercore.guide.rules", "particlefilter.guide.keys"}) {
            ModuleRegistries.GUIDE.add(section);
        }
    }

    /** The settings opened with Config in the loader's mod list; in a world they also open the menu. */
    public static Screen configScreen(Screen parent) {
        return new SettingsScreen(parent);
    }

    private static KeyMapping key(String name) {
        return new KeyMapping("key.particlefilter." + name, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, CATEGORY);
    }

    private static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal(COMMAND)
            .executes(ctx -> openNextTick(() -> new ParticleFilterScreen(null, null)))
            .then(Commands.literal("scan").executes(ctx -> openNextTick(ParticleFilter::scanAndOpen)))
            .then(Commands.literal("hidden").executes(ctx -> openNextTick(() -> new ParticleFilterScreen(null, HiddenPage.ID))))
            .then(Commands.literal("zones").executes(ctx -> openNextTick(() -> new ParticleFilterScreen(null, ZonesPage.ID)))));
    }

    private static int openNextTick(Supplier<Screen> screen) {
        pendingScreen = screen;
        return 1;
    }

    /** Starts a scan at the crosshair and opens the Scan tab, which fills in when the scan finishes. */
    private static Screen scanAndOpen() {
        ParticleScan.start();
        return new ParticleFilterScreen(null, ScanPage.ID);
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
        while (OPEN_MENU.consumeClick()) mc.setScreen(new ParticleFilterScreen(null, null));
        while (SCAN.consumeClick()) mc.setScreen(scanAndOpen());
        while (TOGGLE_OUTLINES.consumeClick()) {
            ZoneRenderer.alwaysShow = !ZoneRenderer.alwaysShow;
            if (mc.player != null) mc.player.displayClientMessage(Component.translatable(ZoneRenderer.alwaysShow
                ? "filtercore.outlines.on" : "filtercore.outlines.off"), true);
        }
        while (TOGGLE_BLOCK.consumeClick()) toggleTargetedBlock(mc);
        updateShowAll(mc);
        while (CYCLE_MODE.consumeClick()) {
            FilterMode mode = PfConfig.mode().next();
            PfConfig.setMode(mode);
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
        boolean changed = held != FilterRules.isShowingAll();
        FilterRules.setShowAll(held);
        if (mc.player == null || mc.level == null) return;
        if (held && (changed || mc.level.getGameTime() % 40 == 0)) {
            mc.player.displayClientMessage(Component.translatable("filtercore.show_all.on").withStyle(ChatFormatting.AQUA), true);
        } else if (changed) {
            mc.player.displayClientMessage(Component.translatable("filtercore.mode.changed",
                Component.translatable(PfConfig.mode().key()).withStyle(ChatFormatting.AQUA)), true);
        }
    }

    private static void toggleTargetedBlock(Minecraft mc) {
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) return;
        Optional<BlockPos> target = GameWorld.targetedBlock();
        if (target.isEmpty()) {
            player.displayClientMessage(Component.translatable("particlefilter.block.no_block").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        BlockState state = mc.level.getBlockState(target.get());
        String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        Component name = state.getBlock().getName();
        String entry = ParticlePattern.blockEntry(id);
        if (!PfConfig.isHiddenEverywhere(ParticlePattern.KIND, entry) && PfConfig.everywhereRuleCovering(ParticlePattern.KIND, entry, FilterRules.tags()) != null) {
            // Hidden by a wildcard or tag entry (even while Active rules pauses it); toggling the exact id would do nothing.
            player.displayClientMessage(Component.translatable("particlefilter.block.by_rule", name).withStyle(ChatFormatting.YELLOW), true);
            return;
        }
        boolean hide = !PfConfig.isHiddenEverywhere(ParticlePattern.KIND, entry);
        PfConfig.setHiddenEverywhere(ParticlePattern.KIND, entry, hide);
        Component message = Component.translatable(hide ? "particlefilter.block.hidden" : "particlefilter.block.shown", name);
        if (hide && !PfConfig.mode().global) {
            // Saved, but not applied until Active rules includes it again.
            message = Component.translatable("particlefilter.block.hidden_paused", name, Component.translatable(PfConfig.mode().key()));
        }
        player.displayClientMessage(message, true);
    }
}
