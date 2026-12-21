package filtercore.api;

import filtercore.FilterCore;
import filtercore.config.CoreConfig;
import filtercore.filter.KindRules;
import filtercore.gui.ModNames;
import filtercore.gui.Theme;
import filtercore.scan.Scan;
import filtercore.world.GameWorld;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * What a filter module may ask of Filter Core, beside adding to {@link ModuleRegistries}: the shared names, opening the
 * menu, the player's rules, and a few helpers. Modules import only {@code filtercore.api}; the rest of the core may
 * change between versions.
 */
public final class Core {

    /** The command that opens the menu, without the slash. */
    public static final String COMMAND = FilterCore.COMMAND;
    /** The keybind category every filter's keys go under. */
    public static final String KEY_CATEGORY = FilterCore.KEY_CATEGORY;

    /** Dot colors for entries in lists ({@link KindMenu#entryColor}): a thing with a registered type, one without, a block or group. */
    public static final int COLOR_TYPED = Theme.TYPED, COLOR_UNTYPED = Theme.UNTYPED, COLOR_BLOCK = Theme.BLOCK;

    private Core() {}

    /** Starts a scan at what the player looks at and returns the menu on the Scan page, to open with setScreen. */
    public static Screen scanAndOpen() {
        return FilterCore.scanAndOpen();
    }

    /** The settings screen, for the loader's Config button in the mod list. */
    public static Screen configScreen(Screen parent) {
        return FilterCore.configScreen(parent);
    }

    /** The block the player looks at, if any within reach. */
    public static Optional<BlockPos> targetedBlock() {
        return GameWorld.targetedBlock();
    }

    /** How a mod's name reads, from its namespace ("create" -> "Create"); the namespace if no mod has it. */
    public static String modName(String namespace) {
        return ModNames.of(namespace);
    }

    /** True if [entry] of [kind] is a switched-on Everywhere rule. */
    public static boolean isHiddenEverywhere(FilterKind kind, String entry) {
        return CoreConfig.isHiddenEverywhere(kind, entry);
    }

    /** Adds [entry] to the Everywhere rules (or switches it back on), or deletes it; saved. A zone-only entry is never added. */
    public static void setHiddenEverywhere(FilterKind kind, String entry, boolean hidden) {
        CoreConfig.setHiddenEverywhere(kind, entry, hidden);
    }

    /**
     * A switched-on Everywhere entry of [kind] other than [entry] that covers it ("*@#c:ores" for
     * "*@minecraft:iron_ore"), whatever Active rules is set to; null if none.
     */
    public static String everywhereRuleCovering(FilterKind kind, String entry) {
        return CoreConfig.everywhereRuleCovering(kind, entry, KindRules.tags());
    }

    /** True while Active rules applies the Everywhere rules (they may be paused, keeping zones only, or all off). */
    public static boolean everywhereRulesApply() {
        return CoreConfig.mode().global;
    }

    /** The language key of the current Active rules setting's name. */
    public static String activeRulesKey() {
        return CoreConfig.mode().key();
    }

    /**
     * Names of the rules hiding [key] of [kind] at the blocks it was seen at, [blocks], right now: [everywhereName] and
     * the names of zones holding one of them. For a scan row's tooltip.
     */
    public static List<String> hiddenBy(FilterKind kind, String key, Collection<BlockPos> blocks, String everywhereName) {
        return Scan.hiddenBy(kind, key, blocks, everywhereName);
    }
}
