package filtercore.gui;

import filtercore.api.ModuleRegistries;
import filtercore.api.SettingSwitch;
import filtercore.gui.widget.FlatButton.Style;
import filtercore.gui.widget.ScrollPanel.Row;
import filtercore.gui.widget.Toggle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

/**
 * Settings opened with Config in the mod list, kept out of the menu so it stays uncluttered: the switches added to
 * {@link ModuleRegistries#SETTINGS} (today walking while a menu screen is open, and lines to zones). In a
 * world it also opens the menu itself.
 */
public class SettingsScreen extends DialogScreen {

    private static final int WIDTH = 320;
    private static final int HEIGHT = 240;
    private static final int ROW_GAP = 3;
    /** Space above a setting's name, and the same below its description. */
    private static final int CARD_TEXT_Y = 7;
    /** Gap between a setting's text and its switch, and between the switch and the card's right edge. */
    private static final int SWITCH_GAP = 10;
    /** Width of the button that opens the menu. */
    private static final int OPEN_MENU_WIDTH = 140;

    public SettingsScreen(Screen parent) {
        super(Component.translatable("filtercore.settings.title"), parent, WIDTH, HEIGHT, ROW_GAP);
    }

    @Override
    protected List<Row> rows(int w) {
        List<Row> rows = new ArrayList<>();
        for (SettingSwitch setting : ModuleRegistries.SETTINGS.all()) rows.add(settingRow(setting, w));
        if (minecraft.level != null) {
            Row open = new Row(BUTTON_HEIGHT + 2 * SECTION_TEXT_Y, (g, x, y, rw, h, hovered) -> {});
            open.add(rowButton(Style.SECONDARY, Component.translatable("filtercore.settings.open_menu"), OPEN_MENU_WIDTH,
                () -> minecraft.setScreen(new FilterMenuScreen(this, null))), (w - OPEN_MENU_WIDTH) / 2);
            rows.add(open);
        }
        return rows;
    }

    /**
     * A card for one setting: its name, a description wrapped below it, and a switch on the right. Texts are the
     * setting's key and [key].description.
     */
    private Row settingRow(SettingSwitch setting, int width) {
        int switchX = width - SWITCH_GAP - Toggle.WIDTH;
        int textWidth = switchX - SWITCH_GAP - CARD_TEXT_X;
        String base = setting.key();
        List<FormattedCharSequence> name = wrap(Component.translatable(base), textWidth);
        List<FormattedCharSequence> description = wrap(Component.translatable(base + ".description"), textWidth);
        int height = textHeight(name.size()) + textHeight(description.size()) + LINE / 2 + 2 * CARD_TEXT_Y;
        Row row = new Row(height, (g, x, y, rw, h, hovered) -> {
            Theme.rect(g, x, y, rw, h, CARD_RADIUS, hovered ? Theme.CARD_HOVER : Theme.CARD);
            Theme.dot(g, x + CARD_DOT_X, y + CARD_TEXT_Y + 2, DOT_SIZE, Theme.ACCENT);
            drawLines(g, name, x + CARD_TEXT_X, y + CARD_TEXT_Y, Theme.TEXT);
            drawLines(g, description, x + CARD_TEXT_X, y + CARD_TEXT_Y + textHeight(name.size()) + LINE / 2, Theme.TEXT_DIM);
        });
        row.add(new Toggle(0, 0, setting.value().getAsBoolean(), Component.translatable(base), setting.set()), switchX);
        return row;
    }
}
