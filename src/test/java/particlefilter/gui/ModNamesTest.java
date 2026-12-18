package particlefilter.gui;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Mod display names, through the lookup the loader installs. */
class ModNamesTest {

    @AfterEach
    void removeLookup() {
        ModNames.install(null);
    }

    @Test
    void withoutALookupTheNamespaceIsTheName() {
        ModNames.install(null);
        assertEquals("geore", ModNames.of("geore"));
        assertEquals("Minecraft", ModNames.of("minecraft"));
    }

    @Test
    void theInstalledLookupNamesLoadedMods() {
        ModNames.install(namespace -> namespace.equals("geore") ? Optional.of("GeOre") : Optional.empty());
        assertEquals("GeOre", ModNames.of("geore"));
        assertEquals("othermod", ModNames.of("othermod"));
    }

    @Test
    void minecraftIsAlwaysMinecraft() {
        ModNames.install(namespace -> Optional.of("Something else"));
        assertEquals("Minecraft", ModNames.of("minecraft"));
    }
}
