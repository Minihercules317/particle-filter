package particlefilter;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.CommandDispatcher;
import filtercore.api.Core;
import filtercore.api.ModuleRegistries;
import filtercore.api.Rules;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.BlockState;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import particlefilter.filter.FilterRules;
import particlefilter.filter.ParticlePattern;
import particlefilter.filter.SpawnContext;
import particlefilter.filter.SpawnObservers;
import particlefilter.gui.ParticleKindMenu;
import particlefilter.scan.ParticleScanner;

import java.util.Optional;

/**
 * Client-only setup of the particle kind: the keybinds, per-tick work, {@code /particles} (now pointing to the core's
 * {@code /filter}), the particle scanner of the
 * core's Scan page, the guide sections and the kind's menu it adds to {@link ModuleRegistries}. Filter Core ({@link FilterCore}) runs those
 * registries from each mod loader's events; on Forge this may run before or after the core's own setup.
 */
public final class ParticleFilter {

    public static final String MOD_ID = "particlefilter";
    /** The command that opened the menu up to 1.3.0; it now answers in chat with the core's {@code /filter}. */
    public static final String OLD_COMMAND = "particles";
    public static final Logger LOGGER = LoggerFactory.getLogger("Particle Filter");

    /** After the core's own pages, guide sections and tick work ({@link ModuleRegistries#CORE}). */
    private static final int AFTER_CORE = ModuleRegistries.CORE + 100;

    private static final KeyMapping SCAN = key("scan");
    private static final KeyMapping TOGGLE_BLOCK = key("toggle_block");

    private ParticleFilter() {}

    public static void init() {
        // The particle kind's rules exist from here on, compiled with every other kind's; made here rather than on
        // first use, which can be on a thread where mods spawn particles.
        Rules.of(ParticlePattern.KIND);
        SpawnObservers.add(ParticleScanner.INSTANCE.observer());
        ModuleRegistries.KINDS.add(ParticleKindMenu.INSTANCE);
        ModuleRegistries.SCANNERS.add(ParticleScanner.INSTANCE);

        // All unbound by default.
        ModuleRegistries.KEYS.add(SCAN);
        ModuleRegistries.KEYS.add(TOGGLE_BLOCK);
        // After the core's tick work, as before the split: its keys came after saving and commands' screens.
        ModuleRegistries.TICK.add(AFTER_CORE, ParticleFilter::handleKeys);
        // A particle call that threw leaves the engine hook's state behind; it is cleared every tick.
        ModuleRegistries.TICK.add(SpawnContext::reset);
        ModuleRegistries.COMMANDS.add(ParticleFilter::registerCommands);
        ModuleRegistries.GUIDE.add("particlefilter.guide.scan");
        ModuleRegistries.GUIDE.add("particlefilter.guide.hide");
        ModuleRegistries.GUIDE.add(AFTER_CORE, "particlefilter.guide.keys");
    }

    private static KeyMapping key(String name) {
        return new KeyMapping("key.particlefilter." + name, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, Core.KEY_CATEGORY);
    }

    /**
     * {@code /particles}, and its old {@code scan}, {@code hidden} and {@code zones}, open nothing: a chat line points
     * to the same {@code /filter} command (owner, 2026-12-19), clickable to put it in the chat box.
     */
    private static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        var command = Commands.literal(OLD_COMMAND).executes(ctx -> pointToFilter(""));
        for (String page : new String[]{"scan", "hidden", "zones"}) command.then(Commands.literal(page).executes(ctx -> pointToFilter(" " + page)));
        dispatcher.register(command);
    }

    private static int pointToFilter(String rest) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return 0;
        String command = "/" + Core.COMMAND + rest;
        Component link = Component.literal(command).withStyle(style -> style.withColor(ChatFormatting.AQUA).withUnderlined(true)
            .withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, command)));
        player.displayClientMessage(Component.translatable("particlefilter.command.moved", link, "/" + OLD_COMMAND + rest), false);
        return 1;
    }

    private static void handleKeys() {
        Minecraft mc = Minecraft.getInstance();
        while (SCAN.consumeClick()) mc.setScreen(Core.scanAndOpen());
        while (TOGGLE_BLOCK.consumeClick()) toggleTargetedBlock(mc);
    }

    private static void toggleTargetedBlock(Minecraft mc) {
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) return;
        Optional<BlockPos> target = Core.targetedBlock();
        if (target.isEmpty()) {
            player.displayClientMessage(Component.translatable("particlefilter.block.no_block").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        BlockState state = mc.level.getBlockState(target.get());
        String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        Component name = state.getBlock().getName();
        String entry = ParticlePattern.blockEntry(id);
        if (!Core.isHiddenEverywhere(ParticlePattern.KIND, entry) && Core.everywhereRuleCovering(ParticlePattern.KIND, entry) != null) {
            // Hidden by a wildcard or tag entry (even while Active rules pauses it); toggling the exact id would do nothing.
            player.displayClientMessage(Component.translatable("particlefilter.block.by_rule", name).withStyle(ChatFormatting.YELLOW), true);
            return;
        }
        boolean hide = !Core.isHiddenEverywhere(ParticlePattern.KIND, entry);
        Core.setHiddenEverywhere(ParticlePattern.KIND, entry, hide);
        Component message = Component.translatable(hide ? "particlefilter.block.hidden" : "particlefilter.block.shown", name);
        if (hide && !Core.everywhereRulesApply()) {
            // Saved, but not applied until Active rules includes it again.
            message = Component.translatable("particlefilter.block.hidden_paused", name, Component.translatable(Core.activeRulesKey()));
        }
        player.displayClientMessage(message, true);
    }
}
