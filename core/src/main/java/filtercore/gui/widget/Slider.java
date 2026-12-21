package filtercore.gui.widget;

import filtercore.gui.Theme;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.function.IntConsumer;

/**
 * A slim slider in the style of {@link Toggle}: a thin track, filled up to a round knob. Drag or click it, or use the
 * arrow keys while it has focus. [onValue] gets the new whole number when the mouse is let go (or a key changes it),
 * not on every step of a drag, since applying a value can rebuild zones and save the config. A live slider
 * ({@link #live}) also reports every step while dragging, to preview the value without saving it.
 */
public final class Slider extends AbstractSliderButton {

    public static final int HEIGHT = 10;
    private static final int TRACK = 4;
    /** Inset of the track from the slider's left and right edges. */
    private static final int TRACK_INSET = 1;
    /** Vanilla maps the mouse to the value across the width minus this much on each side; the knob's center follows. */
    private static final int MOUSE_INSET = 4;

    private final Component name;
    private final int min;
    private final int max;
    private final IntConsumer onValue;
    private final Anim hover = new Anim(0);
    private int applied;
    /** Called with every new value while dragging, before [onValue] gets the last one; null if not live. */
    private IntConsumer onStep;
    private int stepped;
    /** True once a step was previewed since the last commit, so the commit applies even if it ends where it began. */
    private boolean steppedSinceCommit;

    /** [name] is only narrated; the page draws the label and the value beside the slider. */
    public Slider(int x, int y, int width, int value, int min, int max, Component name, IntConsumer onValue) {
        super(x, y, width, HEIGHT, name, (value - min) / (double) (max - min));
        this.name = name;
        this.min = min;
        this.max = max;
        this.onValue = onValue;
        this.applied = value;
        this.stepped = value;
        updateMessage();
    }

    /** Also reports each new value while the knob moves, to [onStep]; [onValue] still gets the final one. */
    public Slider live(IntConsumer onStep) {
        this.onStep = onStep;
        return this;
    }

    public Slider tooltip(Component tooltip) {
        setTooltip(Tooltip.create(tooltip));
        setTooltipDelay(FlatButton.TOOLTIP_DELAY);
        return this;
    }

    /** The value shown now, while dragging too. */
    public int intValue() {
        return min + (int) Math.round(value * (max - min));
    }

    @Override
    protected void updateMessage() {
        setMessage(CommonComponents.optionNameValue(name, Component.literal(Integer.toString(intValue()))));
    }

    @Override
    protected void applyValue() {
        // Applied in commit(), once the drag ends; a live slider previews each step.
        int now = intValue();
        if (onStep == null || now == stepped) return;
        stepped = now;
        steppedSinceCommit = true;
        onStep.accept(now);
    }

    @Override
    public void onRelease(double mouseX, double mouseY) {
        super.onRelease(mouseX, mouseY);
        commit();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        boolean handled = super.keyPressed(keyCode, scanCode, modifiers);
        if (handled) commit();
        return handled;
    }

    /**
     * Ends a drag: applies the value if it changed. Screens call this when the mouse is let go anywhere, since 1.20.1
     * only tells the widget under the mouse, so a drag let go past the slider's end would never be applied.
     * Calling it again does nothing.
     */
    public void finishDrag() {
        commit();
    }

    private void commit() {
        int now = intValue();
        if (now == applied && !steppedSinceCommit) return;
        applied = now;
        stepped = now;
        steppedSinceCommit = false;
        onValue.accept(now);
    }

    @Override
    public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        float h = hover.to(active && isHoveredOrFocused() ? 1 : 0, Anim.FADE);
        int x = getX(), y = getY(), w = getWidth();
        int knobCenter = x + MOUSE_INSET + (int) Math.round(value * (w - 2 * MOUSE_INSET));
        int trackY = y + (HEIGHT - TRACK) / 2;
        Theme.rect(g, x + TRACK_INSET, trackY, w - 2 * TRACK_INSET, TRACK, TRACK / 2, Theme.mix(Theme.SWITCH_TRACK, Theme.SWITCH_TRACK_HOVER, h));
        Theme.rect(g, x + TRACK_INSET, trackY, Math.max(TRACK, knobCenter - x - TRACK_INSET), TRACK, TRACK / 2, Theme.mix(Theme.ACCENT_DARK, Theme.ACCENT_DARK_HOVER, h));
        Theme.dot(g, knobCenter - HEIGHT / 2, y, HEIGHT, Theme.mix(Theme.ACCENT, Theme.ACCENT_HOVER, h));
    }
}
