package renderfilter;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import filtercore.api.KindMenu;
import filtercore.api.RuleMode;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LangFileTest {

    private static JsonObject lang() throws Exception {
        try (InputStream in = LangFileTest.class.getResourceAsStream("/assets/renderfilter/lang/en_us.json")) {
            assertNotNull(in, "Render Filter's en_us.json is missing");
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    @Test
    void everyKeyUsesTheModsPrefix() throws Exception {
        for (String key : lang().keySet()) assertTrue(key.startsWith("renderfilter."), key);
    }

    @Test
    void theMenusTextsExist() throws Exception {
        JsonObject lang = lang();
        List<String> keys = new ArrayList<>();
        for (KindMenu menu : List.of(RenderKinds.BLOCK_ENTITY_MENU, RenderKinds.FROZEN_BLOCK_ENTITY_MENU, RenderKinds.ENTITY_MENU)) {
            keys.add(menu.nameKey());
            if (menu.addBox() == null) continue;
            keys.add(menu.addBox().labelKey());
            keys.add(menu.addBox().hintKey());
            for (KindMenu.AddButton button : menu.addBox().buttons()) {
                keys.add(button.labelKey());
                keys.add(button.tooltipKey());
            }
        }
        for (RuleMode mode : RenderScanner.BLOCK_ENTITIES.modes()) {
            keys.add(mode.labelKey());
            keys.add(mode.tooltipKey());
        }
        for (String name : List.of("heading.tooltip")) {
            keys.add(RenderScanner.BLOCK_ENTITIES.key(name));
            keys.add(RenderScanner.ENTITIES.key(name));
        }
        for (String key : keys) assertTrue(lang.has(key), "missing " + key);
    }
}
