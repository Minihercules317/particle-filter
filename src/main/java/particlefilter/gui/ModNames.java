package particlefilter.gui;

import java.util.Optional;
import java.util.function.Function;

/**
 * Display names of mods by namespace, for describing rules and grouping scan results. The loader entry point installs
 * the lookup that reads the loaded mods, so this class runs without the game.
 */
public final class ModNames {

    private static volatile Function<String, Optional<String>> lookup;

    private ModNames() {}

    /** Sets how a namespace's loaded mod is named; null removes it, leaving every name its namespace. */
    public static void install(Function<String, Optional<String>> modName) {
        lookup = modName;
    }

    /** The name the mod gives itself ("GeOre" for "geore"), or the namespace if no loaded mod has it. */
    public static String of(String namespace) {
        if (namespace.equals("minecraft")) return "Minecraft";
        Function<String, Optional<String>> modName = lookup;
        return modName == null ? namespace : modName.apply(namespace).orElse(namespace);
    }
}
