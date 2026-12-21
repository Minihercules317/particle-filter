package filtercore.gui.widget;

import filtercore.gui.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

//? if >1.20.1
import java.time.Duration;

/** A flat, rounded button. The style decides its colors and whether the label is centered or left-aligned. */
public class FlatButton extends AbstractButton {

    public enum Style {
        /** Regular action on a raised background. */
        SECONDARY,
        /** The main action of a page, in the accent color. */
        PRIMARY,
        /** Destructive action; while {@link #selected} it asks for confirmation in solid red. */
        DANGER,
        /** No background until hovered, for small actions inside rows. */
        GHOST,
        /** Sidebar page link; {@link #selected} marks the current page. */
        NAV,
        /** One choice of several, with a dot that lights up when {@link #selected}. */
        OPTION
    }

    //? if >1.20.1 {
    public static final Duration TOOLTIP_DELAY = Duration.ofMillis(350);
    //?} else
    //public static final int TOOLTIP_DELAY = 350;

    /** Corner radius of buttons at least {@link #ROUND_HEIGHT} tall, and of smaller ones. */
    private static final int RADIUS = 3;
    private static final int SMALL_RADIUS = 2;
    private static final int ROUND_HEIGHT = 16;
    /** Room kept between a label and the button's left and right edges. */
    private static final int LABEL_PAD = 3;
    /** Inset of a running progress bar from the button's edges. */
    private static final int PROGRESS_INSET = 1;
    /** A page link: its text's left inset, the room right of the text or badge, and the gap between text and badge. */
    private static final int NAV_TEXT_X = 10;
    private static final int NAV_RIGHT = 6;
    private static final int NAV_BADGE_GAP = 6;
    /** The bar marking the current page: its width, and its inset from the button's top and bottom. */
    private static final int NAV_BAR_WIDTH = 2;
    private static final int NAV_BAR_INSET = 4;
    /** A choice's dot: its left inset and size; then the gap to the text. */
    private static final int OPTION_DOT_X = 6;
    private static final int OPTION_DOT = 6;
    private static final int OPTION_DOT_GAP = 5;
    private static final int OPTION_TEXT_X = OPTION_DOT_X + OPTION_DOT + OPTION_DOT_GAP;

    private final Style style;
    private final Runnable onPress;
    private final Anim hover = new Anim(0);
    private boolean selected;
    private String badge;
    private float progress = -1;

    public FlatButton(Style style, Component label, int x, int y, int width, int height, Runnable onPress) {
        super(x, y, width, height, label);
        this.style = style;
        this.onPress = onPress;
    }

    public FlatButton selected(boolean selected) {
        this.selected = selected;
        return this;
    }

    /** Small text on the right, such as a count. */
    public FlatButton badge(String badge) {
        this.badge = badge;
        return this;
    }

    public FlatButton tooltip(Component tooltip) {
        setTooltip(Tooltip.create(tooltip));
        setTooltipDelay(TOOLTIP_DELAY);
        return this;
    }

    /** Fills the button from the left as a progress bar; negative hides it. */
    public void setProgress(float progress) {
        this.progress = progress;
    }

    @Override
    public void onPress() {
        onPress.run();
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Font font = Minecraft.getInstance().font;
        float h = hover.to(active && isHoveredOrFocused() ? 1 : 0, Anim.FADE);
        int x = getX(), y = getY(), w = getWidth(), ht = getHeight();
        int radius = ht >= ROUND_HEIGHT ? RADIUS : SMALL_RADIUS;
        int textColor = Theme.TEXT;

        switch (style) {
            case PRIMARY -> {
                if (!active) {
                    Theme.rect(g, x, y, w, ht, radius, Theme.CONTROL);
                    textColor = Theme.TEXT_FAINT;
                } else {
                    Theme.rect(g, x, y, w, ht, radius, Theme.mix(Theme.ACCENT, Theme.ACCENT_HOVER, h));
                    textColor = Theme.ON_ACCENT;
                }
            }
            case SECONDARY -> {
                Theme.rect(g, x, y, w, ht, radius, active ? Theme.mix(Theme.CONTROL, Theme.CONTROL_HOVER, h) : Theme.fade(Theme.CONTROL, 0.5f));
                if (!active) textColor = Theme.TEXT_FAINT;
            }
            case DANGER -> {
                if (selected) {
                    Theme.rect(g, x, y, w, ht, radius, Theme.mix(Theme.DANGER, Theme.DANGER_HOVER, h));
                    textColor = Theme.ON_DANGER;
                } else {
                    Theme.rect(g, x, y, w, ht, radius, Theme.mix(Theme.DANGER_BG, Theme.DANGER_BG_HOVER, h));
                    textColor = active ? Theme.DANGER : Theme.TEXT_FAINT;
                }
            }
            case GHOST -> {
                if (h > 0) Theme.rect(g, x, y, w, ht, radius, Theme.fade(Theme.CONTROL_HOVER, h));
                textColor = active ? Theme.mix(Theme.TEXT_DIM, Theme.TEXT, h) : Theme.TEXT_FAINT;
            }
            case NAV -> {
                if (selected) Theme.rect(g, x, y, w, ht, radius, Theme.CARD_HOVER);
                else if (h > 0) Theme.rect(g, x, y, w, ht, radius, Theme.fade(Theme.CARD, h));
                if (selected) Theme.rect(g, x, y + NAV_BAR_INSET, NAV_BAR_WIDTH, ht - 2 * NAV_BAR_INSET, NAV_BAR_WIDTH / 2, Theme.ACCENT);
                textColor = selected ? Theme.TEXT : Theme.mix(Theme.TEXT_DIM, Theme.TEXT, h);
            }
            case OPTION -> {
                if (selected) Theme.rect(g, x, y, w, ht, radius, Theme.CARD_HOVER);
                else if (h > 0) Theme.rect(g, x, y, w, ht, radius, Theme.fade(Theme.CARD, h));
                textColor = selected ? Theme.TEXT : Theme.mix(Theme.TEXT_DIM, Theme.TEXT, h);
            }
        }

        if (progress >= 0) {
            int filled = Math.round((w - 2 * PROGRESS_INSET) * Math.min(1, progress));
            Theme.rect(g, x, y, w, ht, radius, Theme.CONTROL);
            if (filled > 0) Theme.rect(g, x + PROGRESS_INSET, y + PROGRESS_INSET, filled, ht - 2 * PROGRESS_INSET, Math.max(0, radius - PROGRESS_INSET), Theme.ACCENT_DARK);
            textColor = Theme.TEXT;
        }

        int textY = y + (ht - Theme.TEXT_HEIGHT) / 2;
        String label = getMessage().getString();
        switch (style) {
            case NAV -> {
                int badgeWidth = badge == null ? 0 : font.width(badge) + NAV_BADGE_GAP;
                Theme.text(g, font, Theme.fit(font, label, w - NAV_TEXT_X - NAV_RIGHT - badgeWidth), x + NAV_TEXT_X, textY, textColor);
                if (badge != null) {
                    Theme.text(g, font, badge, x + w - NAV_RIGHT - font.width(badge), textY, selected ? Theme.ACCENT : Theme.TEXT_FAINT);
                }
            }
            case OPTION -> {
                Theme.dot(g, x + OPTION_DOT_X, y + (ht - OPTION_DOT) / 2, OPTION_DOT, selected ? Theme.ACCENT : Theme.mix(Theme.CONTROL, Theme.CONTROL_HOVER, h));
                Theme.text(g, font, Theme.fit(font, label, w - OPTION_TEXT_X - LABEL_PAD), x + OPTION_TEXT_X, textY, textColor);
            }
            default -> Theme.centered(g, font, Theme.fit(font, label, w - 2 * LABEL_PAD), x + w / 2, textY, textColor);
        }
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
