package filtercore.gui.widget;

import filtercore.gui.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;

/**
 * A slim on/off switch: a thin track with a round knob that slides across when flipped. With a label, the label sits
 * to the right and is part of the clickable area. A switch for a group can show "partly on" ({@link #partial}): the
 * knob rests in the middle, and flipping it switches the whole group on.
 */
public class Toggle extends AbstractButton {

    public static final int WIDTH = 18;
    public static final int HEIGHT = 10;
    private static final int TRACK = 4;
    /** Inset of the track from the switch's left and right edges. */
    private static final int TRACK_INSET = 1;
    private static final int LABEL_GAP = 6;
    /** How far below centered a labelled switch's text sits. */
    private static final int LABEL_DROP = 1;
    /** How fast the knob slides ({@link Anim#to}). */
    private static final float KNOB_SPEED = 18;

    private final Consumer<Boolean> onChange;
    private final Anim knob;
    private final Anim hover = new Anim(0);
    private final boolean labelled;
    private boolean value;
    private boolean partial;

    /** [name] is only narrated; the switch shows no text. */
    public Toggle(int x, int y, boolean value, Component name, Consumer<Boolean> onChange) {
        this(x, y, value, name, onChange, false);
    }

    private Toggle(int x, int y, boolean value, Component name, Consumer<Boolean> onChange, boolean labelled) {
        super(x, y, labelled ? WIDTH + LABEL_GAP + Minecraft.getInstance().font.width(name) : WIDTH, HEIGHT, name);
        this.value = value;
        this.onChange = onChange;
        this.knob = new Anim(value ? 1 : 0);
        this.labelled = labelled;
    }

    /** A switch with [label] drawn after it; clicking the label flips it too. */
    public static Toggle labelled(int x, int y, boolean value, Component label, Consumer<Boolean> onChange) {
        return new Toggle(x, y, value, label, onChange, true);
    }

    public Toggle tooltip(Component tooltip) {
        setTooltip(Tooltip.create(tooltip));
        setTooltipDelay(FlatButton.TOOLTIP_DELAY);
        return this;
    }

    public boolean value() {
        return value;
    }

    /** True while the switch shows as partly on. */
    public boolean isPartial() {
        return partial;
    }

    /** Shows the switch as partly on while it is off: some of what it stands for is on. */
    public Toggle partial(boolean partial) {
        this.partial = partial && !value;
        if (this.partial) knob.set(0.5f);
        return this;
    }

    @Override
    public void onPress() {
        value = !value;
        partial = false;
        onChange.accept(value);
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        float t = knob.to(value ? 1 : partial ? 0.5f : 0, KNOB_SPEED);
        float h = hover.to(active && isHoveredOrFocused() ? 1 : 0, Anim.FADE);
        int x = getX(), y = getY();
        int trackOff = Theme.mix(Theme.SWITCH_TRACK, Theme.SWITCH_TRACK_HOVER, h);
        int trackOn = Theme.mix(Theme.ACCENT_DARK, Theme.ACCENT_DARK_HOVER, h);
        int track = Theme.mix(trackOff, trackOn, t);
        int knobColor = Theme.mix(Theme.mix(Theme.KNOB, Theme.KNOB_HOVER, h), Theme.mix(Theme.ACCENT, Theme.ACCENT_HOVER, h), t);
        if (!active) {
            track = Theme.fade(track, 0.4f);
            knobColor = Theme.KNOB_LOCKED;
        }
        Theme.rect(g, x + TRACK_INSET, y + (HEIGHT - TRACK) / 2, WIDTH - 2 * TRACK_INSET, TRACK, TRACK / 2, track);
        Theme.dot(g, x + Math.round(t * (WIDTH - HEIGHT)), y, HEIGHT, knobColor);
        if (labelled) {
            Font font = Minecraft.getInstance().font;
            Theme.text(g, font, getMessage(), x + WIDTH + LABEL_GAP, y + (HEIGHT - Theme.TEXT_HEIGHT) / 2 + LABEL_DROP,
                active ? Theme.mix(Theme.TEXT_DIM, Theme.TEXT, h) : Theme.TEXT_FAINT);
        }
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        output.add(NarratedElementType.TITLE, CommonComponents.optionNameValue(getMessage(), CommonComponents.optionStatus(value)));
    }
}
