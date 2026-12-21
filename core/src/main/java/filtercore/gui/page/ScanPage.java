package filtercore.gui.page;

import filtercore.api.FilterKind;
import filtercore.api.KindMenu;
import filtercore.api.ModuleRegistries;
import filtercore.api.RuleMode;
import filtercore.api.Scanner;
import filtercore.config.CoreConfig;
import filtercore.config.Zone;
import filtercore.config.ZoneColors;
import filtercore.api.EntryPattern;
import filtercore.filter.KindRules;
import filtercore.gui.ModNames;
import filtercore.gui.FilterMenuScreen;
import filtercore.gui.BaseScreen;
import filtercore.gui.Theme;
import filtercore.gui.ZoneEditScreen;
import filtercore.gui.widget.FlatButton;
import filtercore.gui.widget.FlatButton.Style;
import filtercore.gui.widget.ScrollPanel.Row;
import filtercore.gui.widget.Slider;
import filtercore.gui.widget.Toggle;
import filtercore.render.Outline;
import filtercore.render.ZoneRenderer;
import filtercore.scan.FittedZones;
import filtercore.scan.KindEntry;
import filtercore.scan.ResultTree;
import filtercore.scan.Scan;
import filtercore.api.ScanResult;
import filtercore.scan.ScanSettings;
import filtercore.scan.ZoneFit;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;

import static filtercore.gui.BaseScreen.CARD_DOT_X;
import static filtercore.gui.BaseScreen.CARD_RADIUS;
import static filtercore.gui.BaseScreen.CARD_TEXT_X;
import static filtercore.gui.BaseScreen.COMPACT_HEIGHT;
import static filtercore.gui.BaseScreen.DOT_SIZE;
import static filtercore.gui.BaseScreen.SMALL_BUTTON_HEIGHT;

/**
 * Records what is around what you're looking at, for every kind a module scans ({@link Scanner}: particles that spawn,
 * block entities and entities drawn...), both what still shows and what your rules hide, to hide it everywhere or in
 * zones there.
 *
 * Texts: the page's own are the only scanner's while there is one, so a module alone reads as before, and the core's
 * ({@code filtercore.scan.*}) with several ({@link #text}); a row's are its kind's scanner's ({@link #rowKey}).
 *
 * Below the header: the scan's length and radius, then a Zone options switch that shows the settings for the zones Here
 * fits (how close spots count as one source, how many zones a particle gets, when zones merge) and the number of zones
 * beside each Here switch. Below those, the results with Everywhere and Here switches, then a line saying where Here
 * hides particles, with buttons to pick that zone and edit it.
 */
public class ScanPage extends Page {

    /** Width of each switch column. */
    private static final int COLUMN = 58;
    private static final int COLUMNS = 2;
    /** Width of the scan button in the header. */
    private static final int SCAN_BUTTON_WIDTH = 80;
    /** Height of a line of controls below the header, with the gap below it. */
    private static final int CONTROL_ROW = SMALL_BUTTON_HEIGHT + 4;
    /** Space from the last line of controls to the list, for the column labels. */
    private static final int LABELS_SPACE = 20;
    /** How far the column labels sit above the list. */
    private static final int COLUMN_LABELS_ABOVE = 12;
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
    private static final int CONTROL_TEXT_Y = (SMALL_BUTTON_HEIGHT - 8) / 2;

    /** Space above a result row's name, and the same below. */
    private static final int RESULT_TEXT_Y = 7;
    /** Gap between a result row's count and its first column; the frequency bar ends at the count's right edge. */
    private static final int COUNT_GAP = 8;
    /** Smallest gap between a result row's name and its count. */
    private static final int NAME_GAP = 7;
    /** How far each level of the tree is indented. */
    private static final int INDENT = 10;
    /** Gap between the mode button and the first column. */
    private static final int MODE_GAP = 2;
    /** Gap between the Here switch and the number of zones beside it. */
    private static final int ZONE_COUNT_GAP = 3;
    /** Width of a grow notice's Grow to fit button. */
    private static final int GROW_WIDTH = 72;
    /** Gap between a notice's text and its button, and between the button and the card's right edge. */
    private static final int NOTICE_GAP = 8;
    /** Space above a notice's text, and the same below. */
    private static final int NOTICE_TEXT_Y = 6;

    /** Width of the Edit zone button at the bottom right. */
    private static final int EDIT_ZONE_WIDTH = 64;
    /** Width of the button left of Edit zone that picks where Here hides particles. */
    private static final int HERE_WIDTH = 76;
    /** Gap between those two buttons. */
    private static final int BUTTON_GAP = 4;
    /** Width both buttons take together, kept clear of the Here line beside them. */
    private static final int FOOTER_BUTTONS_WIDTH = HERE_WIDTH + BUTTON_GAP + EDIT_ZONE_WIDTH;
    /** Gap between the Here line and those buttons. */
    private static final int FOOTER_GAP = 16;

    private FlatButton scanButton;
    /** The scan the page was built for ({@link Scan#generation}). */
    private int shownScanGeneration;
    /** The scan the list shows, which can be newer while a box is typed in ([tick]). */
    private int listedScanGeneration;
    /**
     * What [render] worked out for the hovered row: the zones hiding its keys and its Here switch. Both read every
     * entry of the zones around it against every key under it, so they are kept while the row, the rules and the scan
     * stay the same rather than worked out each frame.
     */
    private record Hover(ResultTree.Node node, int revision, int generation, ResultTree.Coverage here, List<Zone> hiding) {}
    private Hover hover;
    private FlatButton editZoneButton;
    private Slider radiusSlider;
    private Slider mergeSlider;
    /** The Zone options laid out in [init]: where each label, control and unit or value sits. */
    private final List<PlacedOption> options = new ArrayList<>();
    /** Top of the list, below the controls and the column labels; set in [init]. */
    private int listTop;
    /** Row hovered this frame (the list paints before {@link #render}), for the Here line and outlines. */
    private ResultTree.Node hoveredNode;
    /** Set while a notice is hovered this frame; it sets the outlines itself. */
    private boolean noticeHovered;

    /** The page's id, to open the menu on it. */
    public static final String ID = "scan";

    public ScanPage(FilterMenuScreen screen) {
        super(screen);
    }

    @Override
    public Component title() {
        return Component.translatable(text("title"));
    }

    /** Seconds left while a scan runs. */
    @Override
    public String badge() {
        return Scan.isRunning() ? Scan.secondsLeft() + "s" : null;
    }

    @Override
    public Component subtitle() {
        List<ScanResult> results = Scan.results();
        if (Scan.isRunning()) {
            return Component.translatable(text("status_running"), Scan.targetName(), Scan.radius());
        } else if (Scan.target() != null) {
            int found = results.size();
            long hidden = results.stream().filter(ScanResult::allHidden).count();
            if (hidden > 0) {
                return Component.translatable(found == 1 ? text("status_done_hidden_one") : text("status_done_hidden"),
                    found, Scan.targetName(), hidden);
            }
            return Component.translatable(found == 1 ? text("status_done_one") : text("status_done"), found, Scan.targetName());
        }
        return Component.translatable(text("status_idle"));
    }

    @Override
    public int actionsWidth() {
        return SCAN_BUTTON_WIDTH;
    }

    private Component buttonLabel() {
        return Scan.isRunning()
            ? Component.translatable(text("running"), Scan.secondsLeft())
            : Component.translatable(text("button"));
    }

    private static Component scanTooltip() {
        return Component.translatable(text("button.tooltip"), ScanSettings.scanRadius(), ScanSettings.scanSeconds());
    }

    /** Unlike the other pages, clears every outline: rows and notices set them while hovered, then {@link #render}. */
    @Override
    public void beforeRender() {
        ZoneRenderer.clear();
        if (scanButton != null) scanButton.setProgress(Scan.isRunning() ? Scan.progress() : -1);
    }

    @Override
    public void tick() {
        if (scanButton == null) return;
        int generation = Scan.generation();
        // A scan started or finished. A slider being dragged would be replaced under the mouse, so wait until it is
        // let go. A box being typed in would lose its focus and text, so until the player leaves it only the list and
        // the Scan button follow; the page is rebuilt after.
        if (generation != shownScanGeneration && !screen.isDraggingSlider()) {
            if (!screen.isTyping()) {
                screen.refresh();
                return;
            }
            if (generation != listedScanGeneration) {
                screen.replaceRows(rows());
                listedScanGeneration = generation;
            }
            scanButton.active = !Scan.isRunning() && !Scan.scanners().isEmpty();
            scanButton.setMessage(buttonLabel());
        } else if (Scan.isRunning()) {
            scanButton.setMessage(buttonLabel());
        }
    }

    @Override
    public void init() {
        int cx = screen.cx(), cw = screen.cw(), bodyTop = screen.bodyTop(), bodyBottom = screen.bodyBottom();
        editZoneButton = null;
        mergeSlider = null;
        scanButton = screen.headerButton(Style.PRIMARY, buttonLabel(), () -> {
            Scan.start();
            screen.refresh();
        }).tooltip(scanTooltip());
        // Without a filter's scanner a scan could find nothing; the empty page says why.
        scanButton.active = !Scan.isRunning() && !Scan.scanners().isEmpty();

        // Length and radius, always shown.
        screen.addSpinner(durationSpinnerX(), bodyTop, SPINNER_WIDTH, ScanSettings.scanSeconds(), ScanSettings.SECONDS.min(), ScanSettings.SECONDS.max(),
            Component.translatable(text("duration.tooltip"), ScanSettings.SECONDS.min(), ScanSettings.SECONDS.max()), seconds -> {
                ScanSettings.setScanSeconds(seconds);
                scanButton.tooltip(scanTooltip());
            });
        radiusSlider = screen.addRenderableWidget(new Slider(radiusSliderX(), bodyTop + (SMALL_BUTTON_HEIGHT - Slider.HEIGHT) / 2,
            radiusSliderWidth(), ScanSettings.scanRadius(), ScanSettings.RADIUS.min(), ScanSettings.RADIUS.max(),
            Component.translatable(text("radius")), blocks -> {
                ScanSettings.setScanRadius(blocks);
                scanButton.tooltip(scanTooltip());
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
        listTop = lastRowY + SMALL_BUTTON_HEIGHT + LABELS_SPACE;

        screen.addPanel(cx, listTop, cw, listBottom() - listTop, 3);
        screen.setRows(rows());
        shownScanGeneration = listedScanGeneration = Scan.generation();
        hover = null;

        if (Scan.target() != null) {
            int editX = cx + cw - EDIT_ZONE_WIDTH;
            int buttonY = bodyBottom - COMPACT_HEIGHT;
            editZoneButton = screen.button(Style.SECONDARY, Component.translatable(text("edit_zone")), editX, buttonY, EDIT_ZONE_WIDTH, COMPACT_HEIGHT,
                () -> {
                    Zone zone = editableZone();
                    if (zone != null) screen.minecraft().setScreen(new ZoneEditScreen(screen, zone));
                }).tooltip(Component.translatable(text("edit_zone.tooltip")));
            Zone current = Scan.hereZone();
            Zone next = Scan.nextHereChoice();
            if (current != null || next != null) {
                Component label = next == null ? Component.translatable(text("here_new"))
                    : Component.literal(Theme.fit(screen.font(), Component.translatable(text("here_use"), next.name).getString(), HERE_WIDTH - 6));
                Component tip = next == null ? Component.translatable(text("here_new.tooltip"))
                    : Component.translatable(text("here_use.tooltip"), next.name);
                screen.button(Style.SECONDARY, label, editX - BUTTON_GAP - HERE_WIDTH, buttonY, HERE_WIDTH, COMPACT_HEIGHT, () -> {
                    Scan.cycleHere();
                    screen.refresh();
                }).tooltip(tip);
            }
        }
    }

    /** Bottom of the result list, above the Here line and its buttons. */
    private int listBottom() {
        return screen.bodyBottom() - LIST_FOOTER;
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

    private static Component radiusText(int blocks) {
        return Component.translatable(blocks == 1 ? text("radius_value_one") : text("radius_value"), blocks);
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

    /** One of the Zone options: its label's and unit's text names ({@link #text}; no unit for the merge value) and its control's width. */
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
                        screen.replaceRows(rows());
                    }).live(percent -> {
                        Scan.previewMergePercent(percent);
                        screen.replaceRows(rows());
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
            screen.replaceRows(rows());
        });
    }

    private static String percentText(int percent) {
        return percent + "%";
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

    // ---------------------------------------------------------------- Texts

    /**
     * The language key of the page's own text [name]: the only scanner's while there is one, so a module alone reads as
     * before, else the core's.
     */
    private static String text(String name) {
        List<Scanner> scanners = Scan.scanners();
        return scanners.size() == 1 ? scanners.get(0).key(name) : "filtercore.scan." + name;
    }

    /** The language key of a row's text [name], from the scanner of its [kind]. */
    private static String rowKey(FilterKind kind, String name) {
        Scanner scanner = Scan.scanner(kind);
        return scanner != null ? scanner.key(name) : "filtercore.scan." + name;
    }

    private static Scanner scannerOf(ResultTree.Node node) {
        return Scan.scanner(node.kind);
    }

    // ---------------------------------------------------------------- Results: a tree of folders

    /** Folders the player opened or closed, by {@link ResultTree.Node#id}; the rest use {@link #openByDefault}. */
    private static final Map<String, Boolean> opened = new HashMap<>();

    /** Kind headings, mod folders and Other start open, so the results show; the folders inside them start closed. */
    private static boolean openByDefault(ResultTree.Node node) {
        return node.role == ResultTree.Role.KIND || node.role == ResultTree.Role.MOD || node.role == ResultTree.Role.OTHER;
    }

    private static boolean isOpen(ResultTree.Node node) {
        return opened.getOrDefault(node.id, openByDefault(node));
    }

    /** Left edge of switch column [i], from the list's left. */
    private int column(int i) {
        return screen.panel().contentWidth() - (COLUMNS - i) * COLUMN;
    }

    /**
     * The results as a tree: a folder per mod (its keys, and what came from its sources), then Other, under a heading
     * per kind when more than one kind is listed. Open folders list what is in them, indented. Below a key, a notice
     * when it has more sources than Here makes zones for, or when a zone hiding it missed spots where it showed.
     */
    private List<Row> rows() {
        List<Row> rows = new ArrayList<>();
        Map<FilterKind, Double> most = new HashMap<>();
        for (ScanResult r : Scan.results()) most.merge(r.kind(), r.weight(), Math::max);
        for (ResultTree.Node node : Scan.tree()) addRows(rows, node, null, null, null, 0, most);
        return rows;
    }

    /**
     * Adds [node]'s row, then its contents while open. [parent] and its switches' coverage ([aboveEverywhere],
     * [aboveHere]) lock the node's switches while the parent's are locked or switched on as a group.
     */
    private void addRows(List<Row> rows, ResultTree.Node node, ResultTree.Node parent, ResultTree.Coverage aboveEverywhere,
                         ResultTree.Coverage aboveHere, int depth, Map<FilterKind, Double> most) {
        EntryPattern.TagCheck tags = KindRules.tags();
        FilterKind ruleKind = Scan.ruleKind(node);
        ResultTree.Coverage everywhere = within(ResultTree.coverage(node, key -> CoreConfig.hiddenEverywhere(ruleKind), tags), parent, aboveEverywhere);
        ResultTree.Coverage here = Scan.target() == null ? null
            : within(Scan.hereCoverage(node), parent, aboveHere);
        rows.add(nodeRow(node, parent == null ? null : parent.role, depth, most.getOrDefault(node.kind, 1.0), everywhere, here));
        if (node.isFolder()) {
            if (isOpen(node)) node.children.forEach(child -> addRows(rows, child, node, everywhere, here, depth + 1, most));
            return;
        }
        String key = node.name;
        KindEntry seen = new KindEntry(node.kind, key);
        Scanner scanner = scannerOf(node);
        if (Scan.hereZone() == null && FittedZones.hasMoreSources(seen) && everywhere.state() != ResultTree.State.ON) {
            int sources = FittedZones.sourcesOf(seen).size();
            rows.add(noticeRow(depth, Component.translatable(rowKey(node.kind, "many_sources"), scanner.name(key), sources, ScanSettings.maxZones()),
                noticeTextRight(), () -> ZoneRenderer.updateOutline(o -> o.withPreviewMore(Scan.previewFor(node.kind, key)))));
        }
        FittedZones.Growth growth = FittedZones.growthFor(node.kind, key);
        if (growth != null) {
            rows.add(growRow(node.kind, depth, Component.translatable(rowKey(node.kind, "grow_notice"), growth.zone().name, scanner.name(key)),
                growTooltip(node.kind, growth.zone(), growth.box()), () -> FittedZones.grow(growth),
                () -> ZoneRenderer.updateOutline(o -> o.withHighlighted(growth.zone()).withPreview(growth.box().aabb()))));
        }
    }

    /** [own] locked by [parent]'s switch [above] where {@link ResultTree#inside} says so; Other locks nothing. */
    private static ResultTree.Coverage within(ResultTree.Coverage own, ResultTree.Node parent, ResultTree.Coverage above) {
        return parent == null || above == null || parent.rules.isEmpty() ? own : ResultTree.inside(own, parent, above);
    }

    /**
     * A folder or key row, indented by [depth]: a folder has an arrow (click the row to open or close it), a key a dot
     * and a bar for its weight next to [most], its kind's heaviest. Then its measure ({@link Scanner#measure}) and the
     * Everywhere and Here switches, which show partly on when only some of a folder's keys are hidden, and can't be
     * switched off while something outside the folder (such as a mod folder above) hides it all. A kind's heading has
     * no Everywhere switch. Dimmed when the rules hid every one.
     */
    private Row nodeRow(ResultTree.Node node, ResultTree.Role parent, int depth, double most, ResultTree.Coverage everywhere, ResultTree.Coverage here) {
        var font = screen.font();
        Scanner scanner = scannerOf(node);
        boolean folder = node.isFolder();
        boolean dim = node.allHidden;
        int indent = depth * INDENT;
        int firstX = column(0);
        String countText = scanner.measure(node.count, node.weight);
        // Kinds with modes keep room for the mode button on every row, so counts line up.
        boolean modeRoom = !scanner.modes().isEmpty();
        int modeX = firstX - MODE_GAP - BaseScreen.MODE_WIDTH;
        int countRight = (modeRoom ? modeX : firstX) - COUNT_GAP;
        var name = screen.wrap(label(node, parent), countRight - font.width(countText) - NAME_GAP - CARD_TEXT_X - indent);
        int color = folder ? Theme.TEXT_DIM : scanner.color(node.name);
        float share = (float) (node.weight / Math.max(most, Double.MIN_NORMAL));
        boolean hereColumn = here != null && !node.rules.isEmpty();
        boolean counts = hereColumn && ScanSettings.zoneOptionsOpen() && Scan.hereZone() == null;
        Row row = new Row(BaseScreen.textHeight(name.size()) + 2 * RESULT_TEXT_Y, (g, x, y, w, h, hovered) -> {
            Theme.rect(g, x + indent, y, w - indent, h, CARD_RADIUS, hovered ? Theme.CARD_HOVER : folder ? Theme.FOLDER : Theme.CARD);
            if (folder) {
                Theme.text(g, font, isOpen(node) ? "▾" : "▸", x + indent + CARD_DOT_X - 1, y + (h - 8) / 2, Theme.TEXT_DIM);
            } else {
                // How much it weighs compared to the heaviest of its kind; none for a key with no weight (nothing timed).
                if (node.weight > 0) g.fill(x + indent + CARD_TEXT_X, y + h - 3, x + indent + CARD_TEXT_X + Math.max(2, Math.round((countRight - indent - CARD_TEXT_X) * share)), y + h - 2,
                    Theme.fade(color, dim ? 0.25f : 0.55f));
                Theme.dot(g, x + indent + CARD_DOT_X, y + (h - DOT_SIZE) / 2, DOT_SIZE, dim ? Theme.fade(color, 0.45f) : color);
            }
            screen.drawLines(g, name, x + indent + CARD_TEXT_X, y + RESULT_TEXT_Y, dim ? Theme.TEXT_DIM : Theme.TEXT);
            Theme.text(g, font, countText, x + countRight - font.width(countText), y + (h - 8) / 2, Theme.TEXT_DIM);
            if (counts) {
                int zones = Scan.hereZoneCount(node);
                // Cyan like the outlines previewed on hover, until it is switched on.
                if (zones > 0) Theme.text(g, font, Integer.toString(zones), x + column(1) + (COLUMN + Toggle.WIDTH) / 2 + ZONE_COUNT_GAP,
                    y + (h - 8) / 2, here.state() == ResultTree.State.ON ? Theme.TEXT_DIM : ZoneColors.NEW_ZONE);
            }
            if (hovered) hoveredNode = node;
        }).tooltip(folder ? folderTooltip(node, parent) : rowTooltip(node));
        if (folder) row.onClick(() -> {
            opened.put(node.id, !isOpen(node));
            screen.replaceRows(rows());
        });
        if (node.rules.isEmpty()) return row;
        RuleMode mode = Scan.mode(node);
        if (mode != null) row.add(modeButton(node, mode), modeX);
        if (node.role != ResultTree.Role.KIND) {
            row.add(columnToggle(everywhere, text("col_everywhere"), everywhereTooltip(node, everywhere),
                on -> Scan.setEverywhere(node, on)), column(0) + (COLUMN - Toggle.WIDTH) / 2);
        }
        if (hereColumn) {
            row.add(columnToggle(here, text("col_zone"), hereTooltip(node, here),
                on -> Scan.setHere(node, on)), column(1) + (COLUMN - Toggle.WIDTH) / 2);
        }
        return row;
    }

    /**
     * The button showing how [node]'s switches apply its rules ([mode]: Freeze, Hide...); a press moves its rules to
     * the next mode. Locked while rules it doesn't own decide its mode.
     */
    private FlatButton modeButton(ResultTree.Node node, RuleMode mode) {
        String name = node.isFolder() ? rulesText(node) : scannerOf(node).name(node.name);
        boolean locked = Scan.modeLocked(node);
        Component tip = Component.translatable(mode.tooltipKey(), name);
        if (locked) tip = Component.empty().append(tip).append("\n").append(Component.translatable("filtercore.scan.mode_locked.tooltip"));
        else tip = Component.empty().append(tip).append("\n").append(Component.translatable("filtercore.scan.mode_switch.tooltip"));
        FlatButton button = screen.rowButton(Style.SECONDARY, Component.translatable(mode.labelKey()), BaseScreen.MODE_WIDTH, () -> {
            Scan.cycleMode(node);
            screen.refreshNextTick();
        }).tooltip(tip);
        button.active = !locked;
        return button;
    }

    /** A column's switch: on, partly on or off as [coverage] says, and locked while it can't go off. */
    private Toggle columnToggle(ResultTree.Coverage coverage, String nameKey, Component tooltip, java.util.function.Consumer<Boolean> set) {
        Toggle toggle = new Toggle(0, 0, coverage.state() == ResultTree.State.ON, Component.translatable(nameKey), on -> {
            set.accept(on);
            screen.refreshNextTick(); // folders above and below, the Here line, buttons and notices follow
        }).partial(coverage.state() == ResultTree.State.PARTIAL);
        toggle.active = !coverage.locked();
        return toggle.tooltip(tooltip);
    }

    /**
     * How a row reads: a kind's name, a mod's name, "Made from GeOre blocks", a key, or inside an id's folder its
     * source.
     */
    private static String label(ResultTree.Node node, ResultTree.Role parent) {
        Scanner scanner = scannerOf(node);
        return switch (node.role) {
            case KIND -> Component.translatable(kindNameKey(node.kind)).getString();
            case MOD -> ModNames.of(node.name);
            case MOD_SOURCES -> Component.translatable(rowKey(node.kind, "group.made_from"), ModNames.of(node.name)).getString();
            case SOURCE_MOD -> Component.translatable(rowKey(node.kind, "group.mod_blocks"), ModNames.of(node.name)).getString();
            case OTHER -> Component.translatable(rowKey(node.kind, "group.other")).getString();
            case ID -> scanner.name(node.name);
            case LEAF -> {
                String source = EntryPattern.sourceOf(node.name);
                boolean underId = parent == ResultTree.Role.ID || parent == ResultTree.Role.SOURCE_MOD;
                yield source != null && underId ? scanner.sourceName(source) : scanner.name(node.name);
            }
        };
    }

    /** The language key of [kind]'s name in the menu ({@link KindMenu#nameKey}), or its id if no menu is added. */
    private static String kindNameKey(FilterKind kind) {
        for (KindMenu menu : ModuleRegistries.KINDS.all()) if (menu.kind().equals(kind)) return menu.nameKey();
        return kind.id();
    }

    /** What a folder holds and what its switches hide. */
    private static Component folderTooltip(ResultTree.Node node, ResultTree.Role parent) {
        if (node.role == ResultTree.Role.OTHER) return Component.translatable(rowKey(node.kind, "group_other.tooltip"), node.leaves.size(), node.count);
        if (node.role == ResultTree.Role.KIND) {
            return Component.translatable(rowKey(node.kind, "heading.tooltip"), label(node, parent), node.leaves.size(), node.count, rulesText(node));
        }
        return Component.translatable(rowKey(node.kind, "group.tooltip"), label(node, parent), node.leaves.size(), node.count, rulesText(node));
    }

    /** The entries a folder's switches add, by name: "All GeOre particles, Everything made from GeOre blocks". */
    private static String rulesText(ResultTree.Node node) {
        Scanner scanner = scannerOf(node);
        return String.join(", ", node.rules.stream().map(scanner::entryName).toList());
    }

    private static Component lockedTooltip(ResultTree.Node node, String columnKey, ResultTree.Coverage coverage) {
        Scanner scanner = scannerOf(node);
        return Component.translatable(rowKey(node.kind, columnKey), String.join(", ", coverage.lockedBy().stream().map(scanner::entryName).toList()));
    }

    private static Component everywhereTooltip(ResultTree.Node node, ResultTree.Coverage coverage) {
        if (coverage.locked()) return lockedTooltip(node, "locked_everywhere.tooltip", coverage);
        if (!node.isFolder()) return Component.translatable(rowKey(node.kind, "everywhere.tooltip"), scannerOf(node).name(node.name));
        return Component.translatable(rowKey(node.kind, "group_everywhere.tooltip"), rulesText(node));
    }

    /** What Here's switch does for [node]: hide it in Here's zone, or in zones fitted to it, and how many. */
    private static Component hereTooltip(ResultTree.Node node, ResultTree.Coverage coverage) {
        if (coverage.locked()) return lockedTooltip(node, "locked_here.tooltip", coverage);
        String name = node.isFolder() ? rulesText(node) : scannerOf(node).name(node.name);
        Zone zone = Scan.hereZone();
        if (zone != null) return Component.translatable(rowKey(node.kind, node.isFolder() ? "group_zone.tooltip" : "zone.tooltip"), name, zone.name);
        String key = rowKey(node.kind, node.isFolder() ? "group_here_fitted.tooltip" : "here_fitted.tooltip");
        return Component.empty().append(Component.translatable(key, name)).append("\n").append(zoneCountText(node, coverage));
    }

    /** How many zones Here hides [node] in, or would if switched on. */
    private static Component zoneCountText(ResultTree.Node node, ResultTree.Coverage here) {
        int count = Scan.hereZoneCount(node);
        String name = node.isFolder() ? rulesText(node) : scannerOf(node).name(node.name);
        String key = rowKey(node.kind, here.state() == ResultTree.State.ON ? "here_count_on" : "here_count_new");
        return count == 1 ? Component.translatable(key + "_one", name) : Component.translatable(key, name, count);
    }

    /** A key's tooltip, from its kind's scanner ({@link Scanner#tooltip}). */
    private static Component rowTooltip(ResultTree.Node node) {
        ScanResult result = Scan.result(node.kind, node.name);
        return result == null ? Component.empty() : scannerOf(node).tooltip(result);
    }

    // ---------------------------------------------------------------- Notices

    /**
     * A notice saying a zone misses some spots where a key of [kind] showed: a warning dot and [text] wrapped beside a
     * Grow to fit button with [tip]. [grow] runs on click, then the page is rebuilt. [whileHovered] runs every frame the
     * card is hovered, to outline the grown zone.
     */
    private Row growRow(FilterKind kind, int depth, Component text, Component tip, Runnable grow, Runnable whileHovered) {
        int buttonX = screen.panel().contentWidth() - GROW_WIDTH - NOTICE_GAP;
        Row row = noticeRow(depth, text, buttonX - NOTICE_GAP, whileHovered);
        row.add(screen.rowButton(Style.SECONDARY, Component.translatable(rowKey(kind, "grow")), GROW_WIDTH, () -> {
            grow.run();
            screen.refreshNextTick();
        }).tooltip(tip), buttonX);
        return row;
    }

    /**
     * A notice card under a key, indented like it ([depth]): a warning dot and [text] wrapped to end [textRight]
     * px from the list's left edge.
     */
    private Row noticeRow(int depth, Component text, int textRight, Runnable whileHovered) {
        int indent = depth * INDENT;
        var lines = screen.wrap(text, textRight - indent - CARD_TEXT_X);
        return new Row(BaseScreen.textHeight(lines.size()) + 2 * NOTICE_TEXT_Y, (g, x, y, w, h, hovered) -> {
            Theme.rect(g, x + indent, y, w - indent, h, CARD_RADIUS, hovered ? Theme.CARD_HOVER : Theme.CARD);
            Theme.dot(g, x + indent + CARD_DOT_X, y + (h - DOT_SIZE) / 2, DOT_SIZE, Theme.WARNING);
            screen.drawLines(g, lines, x + indent + CARD_TEXT_X, y + NOTICE_TEXT_Y, Theme.TEXT);
            if (hovered) {
                noticeHovered = true;
                whileHovered.run();
            }
        });
    }

    /** A notice's text right edge when it has no button. */
    private int noticeTextRight() {
        return screen.panel().contentWidth() - NOTICE_GAP;
    }

    /** Tooltip of a Grow to fit button: the zone's size now and after, and a warning if it hits the size limit. */
    private static Component growTooltip(FilterKind kind, Zone zone, ZoneFit.Box grown) {
        Component tip = Component.translatable(rowKey(kind, "grow.tooltip"), zone.name, zone.sizeText(), grown.sizeText());
        return grown.capped() ? Component.empty().append(tip).append("\n").append(Component.translatable(rowKey(kind, "grow.capped"), Zone.MAX_SIZE)) : tip;
    }

    // ---------------------------------------------------------------- Drawing

    /** The zone Edit zone opens: Here's zone, or the one zone the latest scan made. Null if there isn't exactly one. */
    private static Zone editableZone() {
        Zone zone = Scan.hereZone();
        if (zone != null) return zone;
        List<Zone> made = FittedZones.managedZones();
        return made.size() == 1 ? made.get(0) : null;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY) {
        int cx = screen.cx(), cw = screen.cw();
        renderLengthAndRadius(g);
        renderOptionLabels(g);
        ResultTree.Node hovered = hoveredNode;
        hoveredNode = null;
        boolean notice = noticeHovered;
        noticeHovered = false;

        if (screen.panel().isEmpty()) {
            int centerY = emptyStateTop(listTop, listBottom());
            switch (EmptyTexts.scan(Scan.scanners().size(), Scan.isRunning(), Scan.target() != null)) {
                case "empty_running" -> screen.drawEmptyState(g, Component.translatable(text("empty_running")),
                    Component.translatable(text("empty_running.body"), Scan.radius()), cx + cw / 2, centerY, cw);
                case "empty_first" -> screen.drawEmptyState(g, Component.translatable(text("empty_first")),
                    Component.translatable(text("empty_first.body"), ScanSettings.scanRadius(), ScanSettings.scanSeconds()), cx + cw / 2, centerY, cw);
                case "empty_none" -> screen.drawEmptyState(g, Component.translatable(text("empty_none")),
                    Component.translatable(text("empty_none.body"), Scan.radius()), cx + cw / 2, centerY, cw);
                default -> screen.drawEmptyState(g, Component.translatable(EmptyTexts.NO_FILTER),
                    Component.translatable(EmptyTexts.NO_FILTER + ".body"), cx + cw / 2, centerY, cw);
            }
        } else {
            renderColumnLabels(g);
        }

        if (Scan.target() == null) return;
        Zone zone = Scan.hereZone();
        if (editZoneButton != null) editZoneButton.active = editableZone() != null;
        Hover hoverInfo = hovered == null ? null : hover(hovered);
        ResultTree.Coverage hoveredHere = hoverInfo == null ? null : hoverInfo.here();
        if (hovered != null) {
            // The zones hiding the hovered row's keys, or where Here would put them.
            Outline outline = ZoneRenderer.outline().withHighlighted(zone).withHighlightedMore(hoverInfo.hiding());
            if (hoveredHere != null && hoveredHere.state() != ResultTree.State.ON) outline = outline.withPreviewMore(Scan.previewFor(hovered));
            ZoneRenderer.setOutline(outline);
        } else if (!notice) {
            // Where Here hides things: its zone, the zones this scan made, or the scanned block where they start.
            Outline outline = ZoneRenderer.outline().withHighlighted(zone);
            if (zone == null) {
                List<Zone> made = FittedZones.managedZones();
                outline = made.isEmpty() ? outline.withPreview(Scan.newZonePreview()) : outline.withHighlightedMore(made);
            }
            ZoneRenderer.setOutline(outline);
        }
        renderHereLine(g, mouseX, mouseY, zone, hovered, hoveredHere, cw - FOOTER_BUTTONS_WIDTH - FOOTER_GAP);
    }

    /** [node]'s {@link Hover}, worked out again only when the row, the rules or the scan changed. */
    private Hover hover(ResultTree.Node node) {
        int revision = CoreConfig.revision(), generation = Scan.generation();
        Hover known = hover;
        if (known != null && known.node() == node && known.revision() == revision && known.generation() == generation) return known;
        ResultTree.Coverage here = node.rules.isEmpty() ? null : Scan.hereCoverage(node);
        hover = new Hover(node, revision, generation, here, Scan.zonesHiding(node));
        return hover;
    }

    /** Column headers above the list: what was found (PARTICLE) on the left and one label per switch column on the right. */
    private void renderColumnLabels(GuiGraphics g) {
        var font = screen.font();
        int cx = screen.cx();
        int y = listTop - COLUMN_LABELS_ABOVE;
        Theme.text(g, font, Theme.caps(text("col_particle")), cx + 2, y, Theme.TEXT_FAINT);
        String[] keys = {text("col_everywhere"), text("col_zone")};
        for (int i = 0; i < keys.length; i++) Theme.centered(g, font, Theme.caps(keys[i]), cx + column(i) + COLUMN / 2, y, Theme.TEXT_FAINT);
    }

    /**
     * The line under the list saying where Here hides things: an existing zone, the zones this scan made, or new zones
     * still to be made. With Zone options open, while a row is hovered, how many zones Here gives that row.
     */
    private void renderHereLine(GuiGraphics g, int mouseX, int mouseY, Zone zone, ResultTree.Node hovered, ResultTree.Coverage hoveredHere, int maxWidth) {
        Component text;
        Component tip;
        int color;
        if (zone != null) {
            text = Component.translatable(text("zone_existing"), zone.name, zone.sizeText());
            tip = Component.translatable(text("zone_existing.tooltip"), zone.name, zone.sizeText(), ZoneEditScreen.volumeText(zone));
            color = ZoneColors.of(zone);
        } else {
            int made = FittedZones.managedZones().size();
            boolean capped = FittedZones.anyCapped();
            tip = Component.translatable(text("zone_fitted.tooltip"), Zone.MAX_SIZE);
            color = capped ? Theme.WARNING : ZoneColors.NEW_ZONE;
            if (hoveredHere != null && ScanSettings.zoneOptionsOpen() && Scan.hereZoneCount(hovered) > 0) {
                text = zoneCountText(hovered, hoveredHere);
                color = ZoneColors.NEW_ZONE;
            } else if (capped) {
                text = Component.translatable(text("zone_capped"));
            } else if (made == 0) {
                text = Component.translatable(text("zone_new"));
            } else {
                text = made == 1 ? Component.translatable(text("zone_made_one")) : Component.translatable(text("zone_made"), made);
            }
        }
        var font = screen.font();
        int cx = screen.cx();
        int y = screen.bodyBottom() - FOOTER_LINE;
        String shown = Theme.fit(font, text.getString(), maxWidth);
        // Shortened to one line, so the tooltip starts with the whole line.
        if (!shown.equals(text.getString())) tip = Component.empty().append(text).append("\n").append(tip);
        Theme.dot(g, cx + DOT_X, y + 1, DOT_SIZE, color);
        Theme.text(g, font, shown, cx + DOT_TEXT_X, y, Theme.TEXT_DIM);
        if (mouseX >= cx && mouseX < cx + DOT_TEXT_X + font.width(shown) && mouseY >= y - 4 && mouseY < y + 12) {
            screen.setTooltipForNextRenderPass(Tooltip.splitTooltip(screen.minecraft(), tip));
        }
    }
}
