package filtercore.gui.widget;

import filtercore.gui.Theme;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

/** Vanilla text box drawn on a flat dark field with an accent outline while focused. */
public final class TextField extends net.minecraft.client.gui.components.EditBox {

    private final Anim focus = new Anim(0);
    //? if >1.20.1 {
    /** True while vanilla draws the text, so it skips its own frame but keeps the bordered text inset. */
    private boolean drawingText;
    //?}

    /** Corner radius of the box. */
    private static final int RADIUS = 3;
    /** Inset of the text from the box's left and right edges, as vanilla draws it. */
    private static final int TEXT_INSET = 4;
    /** Inset of the clip that keeps a long hint inside the box. */
    private static final int CLIP_INSET = 2;

    public TextField(Font font, int x, int y, int width, int height, Component name) {
        super(font, x, y, width, height, name);
        //? if >1.20.1
        setTextShadow(false); // 1.20.1 always draws text box text with a shadow
        setTextColor(Theme.rgb(Theme.TEXT));
    }

    public TextField tooltip(Component tooltip) {
        setTooltip(Tooltip.create(tooltip));
        setTooltipDelay(FlatButton.TOOLTIP_DELAY);
        return this;
    }

    //? if >1.20.1 {
    @Override
    public boolean isBordered() {
        return !drawingText && super.isBordered();
    }
    //?}

    @Override
    public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        float f = focus.to(isFocused() ? 1 : 0, Anim.FADE);
        int border = Theme.mix(isHovered() ? Theme.CONTROL_HOVER : Theme.CONTROL, Theme.ACCENT, f);
        Theme.outlined(g, getX(), getY(), getWidth(), getHeight(), RADIUS, border, Theme.FIELD);
        // Vanilla doesn't clip the hint, so a long one would run past the field.
        g.enableScissor(getX() + CLIP_INSET, getY(), getX() + getWidth() - CLIP_INSET, getY() + getHeight());
        //? if >1.20.1 {
        // Vanilla insets bordered text by 4 px but only reserves that space while it also draws its frame;
        // narrowing the box for the draw keeps long text inside the field.
        int width = getWidth();
        drawingText = true;
        setWidth(width - 2 * TEXT_INSET);
        try {
            super.renderWidget(g, mouseX, mouseY, partialTick);
        } finally {
            setWidth(width);
            drawingText = false;
        }
        //?} else {
        /*// Vanilla draws its frame whenever the box is bordered, so draw the text unbordered at the bordered inset.
        // Clicks still see a bordered box, which places the cursor right.
        int x = getX(), y = getY(), width = getWidth();
        setBordered(false);
        setPosition(x + TEXT_INSET, y + (getHeight() - Theme.TEXT_HEIGHT) / 2);
        setWidth(width - 2 * TEXT_INSET);
        try {
            super.renderWidget(g, mouseX, mouseY, partialTick);
        } finally {
            setBordered(true);
            setPosition(x, y);
            setWidth(width);
        }
        *///?}
        g.disableScissor();
    }
}
