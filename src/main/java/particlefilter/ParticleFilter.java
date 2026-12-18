package particlefilter;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.CommandDispatcher;
import filtercore.FilterCore;
import filtercore.api.MenuPage;
import filtercore.api.ModuleRegistries;
import filtercore.config.PfConfig;
import filtercore.filter.KindRules;
import filtercore.gui.ParticleFilterScreen;
import filtercore.gui.page.HiddenPage;
import filtercore.gui.page.ZonesPage;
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

import java.util.Optional;

/**
 * Client-only setup of the particle kind: the keybinds, per-tick work, {@code /particles}, the Scan page, the guide
 * sections and the kind's menu it adds to {@link ModuleRegistries}, after the core's own setup ({@link FilterCore}).
 * The loader entry points in {@code particlefilter.loader} run those registries from each mod loader's events.
 */
public final class ParticleFilter {

    public static final String MOD_ID = "particlefilter";
    public static final String COMMAND = "particles";
    public static final Logger LOGGER = LoggerFactory.getLogger("Particle Filter");

    /** After the core's own pages, guide sections and tick work ({@link ModuleRegistries#CORE}). */
    private static final int AFTER_CORE = ModuleRegistries.CORE + 100;

    private static final KeyMapping SCAN = key("scan");
    private static final KeyMapping TOGGLE_BLOCK = key("toggle_block");

    private ParticleFilter() {}

    public static void init() {
        // Scan results point at places in one dimension, so a change of world or dimension drops them.
        WorldKey.onChange(change -> ParticleScan.reset());
        // The particle kind's rules exist from here on, compiled with every other kind's; made here rather than on
        // first use, which can be on a thread where mods spawn particles.
        KindRules.of(ParticlePattern.KIND);
        SpawnObservers.add(ParticleScan.observer());
        PfConfig.onZoneEditedByHand(ParticleScan::stopFitting);
        ModuleRegistries.KINDS.add(ParticleKindMenu.INSTANCE);
        ScanSettings.register();

        // All unbound by default.
        ModuleRegistries.KEYS.add(SCAN);
        ModuleRegistries.KEYS.add(TOGGLE_BLOCK);
        ModuleRegistries.TICK.add(ParticleScan::tick);
        // After the core's tick work, as before the split: its keys came after saving and commands' screens.
        ModuleRegistries.TICK.add(AFTER_CORE, ParticleFilter::handleKeys);
        ModuleRegistries.COMMANDS.add(ParticleFilter::registerCommands);
        // Before the core's Hidden and Zones pages, so Scan is the first page.
        ModuleRegistries.PAGES.add(new MenuPage(ScanPage.ID, "particlefilter.tab.scan", ScanPage::new));
        ModuleRegistries.GUIDE.add("particlefilter.guide.scan");
        ModuleRegistries.GUIDE.add("particlefilter.guide.hide");
        ModuleRegistries.GUIDE.add(AFTER_CORE, "particlefilter.guide.keys");
    }

    private static KeyMapping key(String name) {
        return new KeyMapping("key.particlefilter." + name, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, FilterCore.KEY_CATEGORY);
    }

    private static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal(COMMAND)
            .executes(ctx -> FilterCore.openNextTick(() -> new ParticleFilterScreen(null, null)))
            .then(Commands.literal("scan").executes(ctx -> FilterCore.openNextTick(ParticleFilter::scanAndOpen)))
            .then(Commands.literal("hidden").executes(ctx -> FilterCore.openNextTick(() -> new ParticleFilterScreen(null, HiddenPage.ID))))
            .then(Commands.literal("zones").executes(ctx -> FilterCore.openNextTick(() -> new ParticleFilterScreen(null, ZonesPage.ID)))));
    }

    /** Starts a scan at the crosshair and opens the Scan tab, which fills in when the scan finishes. */
    private static Screen scanAndOpen() {
        ParticleScan.start();
        return new ParticleFilterScreen(null, ScanPage.ID);
    }

    private static void handleKeys() {
        Minecraft mc = Minecraft.getInstance();
        while (SCAN.consumeClick()) mc.setScreen(scanAndOpen());
        while (TOGGLE_BLOCK.consumeClick()) toggleTargetedBlock(mc);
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
