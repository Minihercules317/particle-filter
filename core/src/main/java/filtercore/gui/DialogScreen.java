package filtercore.gui;

import filtercore.gui.widget.ScrollPanel.Row;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * A small window centered over the game: a Back button with the title beside it, a divider, and one scrolling list
 * below. The quick start guide and the settings are made this way; each gives its size and its list's rows.
 */
public abstract class DialogScreen extends BaseScreen {

    /** Inset of the Back button from the window's top left, gap between it and the title, and space below the list. */
    private static final int PAD = 10;
    /** Inset of the divider and the list from the window's left edge (and the divider's from the right). */
    private static final int LIST_X = 12;
    /** Inset of the list from the window's right edge. */
    private static final int LIST_RIGHT = 6;
    /** Top of the divider under the title, from the window top. */
    private static final int DIVIDER_Y = 31;
    /** Top of the list, from the window top. */
    private static final int LIST_TOP = DIVIDER_Y + 5;
    /** Smallest room kept between the window and each edge of the screen. */
    private static final int SCREEN_MARGIN = 8;

    private final int maxWidth, maxHeight, rowGap;
    private int wx, wy, ww, wh;
    private int titleX;

    /** A window at most [maxWidth] x [maxHeight], with [rowGap] between the list's rows. */
    protected DialogScreen(Component title, Screen parent, int maxWidth, int maxHeight, int rowGap) {
        super(title, parent);
        this.maxWidth = maxWidth;
        this.maxHeight = maxHeight;
        this.rowGap = rowGap;
    }

    /** The list's rows, for a list [width] wide. */
    protected abstract List<Row> rows(int width);

    @Override
    protected void init() {
        ww = Math.min(width - 2 * SCREEN_MARGIN, maxWidth);
        wh = Math.min(height - 2 * SCREEN_MARGIN, maxHeight);
        wx = (width - ww) / 2;
        wy = (height - wh) / 2;

        var back = backButton(wx + PAD, wy + PAD);
        titleX = back.getX() + back.getWidth() + PAD;
        addPanel(wx + LIST_X, wy + LIST_TOP, ww - LIST_X - LIST_RIGHT, wh - LIST_TOP - PAD, rowGap);
        setRows(rows(panel.contentWidth()));
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, Theme.SCRIM);
        Theme.rect(g, wx, wy, ww, wh, WINDOW_RADIUS, Theme.WINDOW);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        // Centered on the Back button.
        Theme.text(g, font, title, titleX, wy + PAD + (SMALL_BUTTON_HEIGHT - textHeight(1)) / 2, Theme.TEXT);
        g.fill(wx + LIST_X, wy + DIVIDER_Y, wx + ww - LIST_X, wy + DIVIDER_Y + 1, Theme.DIVIDER);
    }
}
