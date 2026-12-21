package filtercore.gui;

import filtercore.api.ModuleRegistries;
import filtercore.gui.widget.ScrollPanel.Row;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** A short quick start guide, opened with the ? button: what each page is for and how hiding works. */
public class GuideScreen extends DialogScreen {

    private static final int WIDTH = 380;
    private static final int HEIGHT = 320;
    private static final int ROW_GAP = 2;

    public GuideScreen(Screen parent) {
        super(Component.translatable("filtercore.guide.title"), parent, WIDTH, HEIGHT, ROW_GAP);
    }

    @Override
    protected List<Row> rows(int w) {
        List<Row> rows = new ArrayList<>();
        // Sections in order; each has a ".title" and a ".body" translation under its key.
        List<String> sections = ModuleRegistries.GUIDE.all();
        for (int i = 0; i < sections.size(); i++) {
            String key = sections.get(i);
            String heading = (i + 1) + ". " + Component.translatable(key + ".title").getString();
            // Styled like a section label, but lined up with the hint text below it.
            rows.add(new Row(SECTION_HEIGHT, (g, x, y, rw, h, hovered) -> Theme.text(g, font, heading, x + HINT_TEXT_X, y + SECTION_TEXT_Y, Theme.ACCENT)));
            rows.add(hintRow(Component.translatable(key + ".body"), w));
        }
        return rows;
    }
}
