package filtercore.gui.page;

import filtercore.config.Zone;
import filtercore.gui.FilterMenuScreen;
import filtercore.gui.Theme;
import filtercore.gui.widget.FlatButton.Style;
import filtercore.gui.widget.Slider;
import filtercore.scan.Scan;
import filtercore.scan.ScanSettings;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

import static filtercore.gui.BaseScreen.SMALL_BUTTON_HEIGHT;
import static filtercore.gui.page.ScanTexts.percentText;
import static filtercore.gui.page.ScanTexts.radiusText;
import static filtercore.gui.page.ScanTexts.text;

/**
 * The controls between the Scan page's header and its results: the scan's length and radius on one line, then a Zone
 * options switch and, while open, the settings for the zones Here fits (how close spots count as one source, how many
 * zones a particle gets, when zones merge), side by side while they fit the page's width and on further lines after.
 */
final class ScanControls {

    /** Height of a line of controls below the header, with the gap below it. */
    private static final int CONTROL_ROW = SMALL_BUTTON_HEIGHT + 4;
    /** Width of the number spinners. */
    private static final int SPINNER_WIDTH = 62;
    /** Gap between a control's label and the control. */
    private static final int LABEL_GAP = 6;
    /** Gap between a control and the unit or value after it ("seconds"). */
    private static final int UNIT_GAP = 5;
    /** Gap between controls sharing a line. */
    private static final int GROUP_GAP = 14;
    /** Narrowest and widest the radius slider gets; it takes the room left on its line between them. */
    private static final int RADIUS_SLIDER_MIN = 40;
    private static final int RADIUS_SLIDER_MAX = 100;
    /** Width of the merge slider. */
    private static final int MERGE_SLIDER_WIDTH = 80;
    /** Room left and right of the Zone options label inside its button. */
    private static final int OPTIONS_PAD = 6;
    /** Text top inside a line of controls. */
    private static final int CONTROL_TEXT_Y = (SMALL_BUTTON_HEIGHT - Theme.TEXT_HEIGHT) / 2;

    private final FilterMenuScreen screen;
    private Slider radiusSlider;
    private Slider mergeSlider;
    /** The Zone options laid out in [init]: where each label, control and unit or value sits. */
    private final List<PlacedOption> options = new ArrayList<>();
    /** Runs when an option regroups the zones: the page rebuilds its list. Set in [init]. */
    private Runnable zonesChanged = () -> {};

    ScanControls(FilterMenuScreen screen) {
        this.screen = screen;
    }

    /**
     * Adds the controls from the top of the page's body. [scanSettingChanged] runs when the length or radius changes,
     * [zonesChanged] when a Zone option regroups the zones. Returns the top of the last line of controls.
     */
    int init(Runnable scanSettingChanged, Runnable zonesChanged) {
        this.zonesChanged = zonesChanged;
        mergeSlider = null;
        int cx = screen.cx(), bodyTop = screen.bodyTop();
        // Length and radius, always shown.
        screen.addSpinner(durationSpinnerX(), bodyTop, SPINNER_WIDTH, ScanSettings.scanSeconds(), ScanSettings.SECONDS.min(), ScanSettings.SECONDS.max(),
            Component.translatable(text("duration.tooltip"), ScanSettings.SECONDS.min(), ScanSettings.SECONDS.max()), seconds -> {
                ScanSettings.setScanSeconds(seconds);
                scanSettingChanged.run();
            });
        radiusSlider = screen.addRenderableWidget(new Slider(radiusSliderX(), bodyTop + (SMALL_BUTTON_HEIGHT - Slider.HEIGHT) / 2,
            radiusSliderWidth(), ScanSettings.scanRadius(), ScanSettings.RADIUS.min(), ScanSettings.RADIUS.max(),
            Component.translatable(text("radius")), blocks -> {
                ScanSettings.setScanRadius(blocks);
                scanSettingChanged.run();
            }).tooltip(Component.translatable(text("radius.tooltip"), ScanSettings.RADIUS.min(), ScanSettings.RADIUS.max())));

        // Zone options: a switch, and the settings below it while open.
        boolean open = ScanSettings.zoneOptionsOpen();
        Component optionsLabel = Component.translatable(open ? text("options_open") : text("options_closed"));
        int optionsY = bodyTop + CONTROL_ROW;
        screen.button(Style.GHOST, optionsLabel, cx, optionsY, screen.font().width(optionsLabel) + 2 * OPTIONS_PAD, SMALL_BUTTON_HEIGHT, () -> {
            ScanSettings.setZoneOptionsOpen(!ScanSettings.zoneOptionsOpen());
            screen.refresh();
        }).tooltip(Component.translatable(text("options.tooltip")));
        int lastRowY = optionsY;
        options.clear();
        if (open) lastRowY = addOptions(optionsY + CONTROL_ROW);
        return lastRowY;
    }

    /** The labels, units and values beside the controls. */
    void render(GuiGraphics g) {
        renderLengthAndRadius(g);
        renderOptionLabels(g);
    }

    // ---------------------------------------------------------------- Length and radius: one line below the header

    private int durationSpinnerX() {
        return screen.cx() + screen.font().width(Component.translatable(text("duration"))) + LABEL_GAP;
    }

    private int radiusLabelX() {
        int durationRight = durationSpinnerX() + SPINNER_WIDTH + UNIT_GAP + screen.font().width(Component.translatable(text("duration_unit")));
        return durationRight + GROUP_GAP;
    }

    private int radiusSliderX() {
        return radiusLabelX() + screen.font().width(Component.translatable(text("radius"))) + LABEL_GAP;
    }

    /** The room left before the value at the line's right end, kept between the narrowest and widest slider. */
    private int radiusSliderWidth() {
        int widestValue = screen.font().width(radiusText(ScanSettings.RADIUS.max()));
        int room = screen.cx() + screen.cw() - widestValue - UNIT_GAP - radiusSliderX();
        return Math.max(RADIUS_SLIDER_MIN, Math.min(RADIUS_SLIDER_MAX, room));
    }

    private void renderLengthAndRadius(GuiGraphics g) {
        var font = screen.font();
        int textY = screen.bodyTop() + CONTROL_TEXT_Y;
        Theme.text(g, font, Component.translatable(text("duration")), screen.cx(), textY, Theme.TEXT_DIM);
        Theme.text(g, font, Component.translatable(text("duration_unit")), durationSpinnerX() + SPINNER_WIDTH + UNIT_GAP, textY, Theme.TEXT_DIM);
        Theme.text(g, font, Component.translatable(text("radius")), radiusLabelX(), textY, Theme.TEXT_DIM);
        int blocks = radiusSlider != null ? radiusSlider.intValue() : ScanSettings.scanRadius();
        Theme.text(g, font, radiusText(blocks), radiusSliderX() + radiusSliderWidth() + UNIT_GAP, textY, Theme.TEXT);
    }

    // ---------------------------------------------------------------- Zone options

    /** One of the Zone options: its label's and unit's text names ({@link ScanTexts#text}; no unit for the merge value) and its control's width. */
    private record Option(String labelKey, int controlWidth, String unitKey) {}

    /** An option placed at (x, y): label at x, control after it. */
    private record PlacedOption(Option option, int x, int y) {}

    private static final Option SOURCE_DISTANCE = new Option("source_distance", SPINNER_WIDTH, "source_distance_unit");
    private static final Option MAX_ZONES = new Option("max_zones", SPINNER_WIDTH, "max_zones_unit");
    private static final Option MERGE = new Option("merge", MERGE_SLIDER_WIDTH, null);

    private int controlX(PlacedOption placed) {
        return placed.x + screen.font().width(Component.translatable(text(placed.option.labelKey))) + LABEL_GAP;
    }

    /** Width of an option with its label and unit or widest value. */
    private int optionWidth(Option option) {
        var font = screen.font();
        int after = option.unitKey != null ? font.width(Component.translatable(text(option.unitKey))) : font.width(percentText(ScanSettings.MERGE_PERCENT.max()));
        return font.width(Component.translatable(text(option.labelKey))) + LABEL_GAP + option.controlWidth + UNIT_GAP + after;
    }

    /**
     * Lays out the Zone options from [top], side by side while they fit the page's width and on further lines after,
     * and adds their controls. Returns the top of the last line.
     */
    private int addOptions(int top) {
        int x = screen.cx(), y = top, right = screen.cx() + screen.cw();
        for (Option option : List.of(SOURCE_DISTANCE, MAX_ZONES, MERGE)) {
            int width = optionWidth(option);
            if (x > screen.cx() && x + width > right) {
                x = screen.cx();
                y += CONTROL_ROW;
            }
            options.add(new PlacedOption(option, x, y));
            x += width + GROUP_GAP;
        }
        for (PlacedOption placed : options) {
            int controlX = controlX(placed);
            if (placed.option == SOURCE_DISTANCE) {
                addSpinner(controlX, placed.y, ScanSettings.sourceDistance(), ScanSettings.SOURCE_DISTANCE.min(), ScanSettings.SOURCE_DISTANCE.max(),
                    Component.translatable(text("source_distance.tooltip"), ScanSettings.SOURCE_DISTANCE.min(), ScanSettings.SOURCE_DISTANCE.max()),
                    Scan::setSourceDistance);
            } else if (placed.option == MAX_ZONES) {
                addSpinner(controlX, placed.y, ScanSettings.maxZones(), ScanSettings.MAX_ZONES.min(), ScanSettings.MAX_ZONES.max(),
                    Component.translatable(text("max_zones.tooltip"), ScanSettings.MAX_ZONES.min(), ScanSettings.MAX_ZONES.max()),
                    Scan::setMaxZones);
            } else {
                // Zones follow the slider live; only the list is rebuilt, so the slider keeps its drag and focus.
                mergeSlider = screen.addRenderableWidget(new Slider(controlX, placed.y + (SMALL_BUTTON_HEIGHT - Slider.HEIGHT) / 2,
                    MERGE_SLIDER_WIDTH, ScanSettings.mergePercent(), ScanSettings.MERGE_PERCENT.min(), ScanSettings.MERGE_PERCENT.max(),
                    Component.translatable(text("merge")), percent -> {
                        Scan.setMergePercent(percent);
                        zonesChanged.run();
                    }).live(percent -> {
                        Scan.previewMergePercent(percent);
                        zonesChanged.run();
                    }).tooltip(Component.translatable(text("merge.tooltip"), Zone.MAX_SIZE)));
            }
        }
        return y;
    }

    /**
     * A spinner whose new value regroups the zones. Only the list is rebuilt, for its notices and counts, so the number
     * box keeps its focus while typing.
     */
    private void addSpinner(int x, int y, int value, int min, int max, Component tooltip, IntConsumer onValue) {
        screen.addSpinner(x, y, SPINNER_WIDTH, value, min, max, tooltip, v -> {
            onValue.accept(v);
            zonesChanged.run();
        });
    }

    private void renderOptionLabels(GuiGraphics g) {
        var font = screen.font();
        for (PlacedOption placed : options) {
            int textY = placed.y + CONTROL_TEXT_Y;
            Theme.text(g, font, Component.translatable(text(placed.option.labelKey)), placed.x, textY, Theme.TEXT_DIM);
            int afterX = controlX(placed) + placed.option.controlWidth + UNIT_GAP;
            if (placed.option.unitKey != null) {
                Theme.text(g, font, Component.translatable(text(placed.option.unitKey)), afterX, textY, Theme.TEXT_DIM);
            } else {
                int percent = mergeSlider != null ? mergeSlider.intValue() : ScanSettings.mergePercent();
                Theme.text(g, font, percentText(percent), afterX, textY, Theme.TEXT);
            }
        }
    }
}
