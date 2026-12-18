package particlefilter;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Each mod's text sits in its own lang file under its own prefix, so the split into two jars takes each mod's own. */
class LangFilesTest {

    private static JsonObject lang(String mod) throws Exception {
        try (InputStream in = LangFilesTest.class.getResourceAsStream("/assets/" + mod + "/lang/en_us.json")) {
            assertNotNull(in, mod + "'s en_us.json is missing");
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    @Test
    void eachModsKeysUseItsOwnPrefix() throws Exception {
        for (String key : lang("filtercore").keySet()) {
            assertTrue(key.startsWith("filtercore."), key);
        }
        for (String key : lang("particlefilter").keySet()) {
            // Keybind names keep their old ids, so binds saved in options.txt still apply.
            assertTrue(key.startsWith("particlefilter.") || key.startsWith("key.particlefilter.")
                || key.equals("key.categories.particlefilter"), key);
        }
    }

    @Test
    void noKeyIsInBothFiles() throws Exception {
        Set<String> both = new HashSet<>(lang("filtercore").keySet());
        both.retainAll(lang("particlefilter").keySet());
        assertEquals(Set.of(), both);
    }
}
