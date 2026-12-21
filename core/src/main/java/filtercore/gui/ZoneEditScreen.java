package filtercore.gui;

import filtercore.api.FilterKind;
import filtercore.api.KindMenu;
import filtercore.api.ModuleRegistries;
import filtercore.config.CoreConfig;
import filtercore.config.Zone;
import filtercore.config.ZoneColors;
import filtercore.gui.widget.FlatButton.Style;
import filtercore.gui.widget.FlatButton;
import filtercore.gui.widget.ScrollPanel.Row;
import filtercore.gui.widget.TextField;
import filtercore.render.ZoneRenderer;
import filtercore.scan.Scan;
import filtercore.world.GameWorld;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

/**
 * Edits one zone in a drawer on the right, leaving the world visible so the zone's outline can be watched while it
 * moves and resizes: name, position (center X/Z, bottom Y), size (Side 1 along X, height, Side 2 along Z, each side
 * labelled with the way it runs from where the player faces), and the particles it hides. Changes apply and save
 * immediately.
 */
public class ZoneEditScreen extends BaseScreen {

    private static final int COORD_LIMIT = 30_000_000;
    private static final int FIELD_ROW = 22;
    /** Inset of the drawer's contents from its left and right edges. */
    private static final int PAD = 10;
    /** Top of the zone's name at the top of the drawer. */
    private static final int TITLE_TOP = 13;
    /** Gap between the Back button and the name's dot. */
    private static final int TITLE_GAP = 8;
    /** Left inset of the name's text past its dot. */
    private static final int TITLE_TEXT_X = 10;
    /** Space between the name's last line and the list. */
    private static final int LIST_GAP = 13;
    /** Space below the footer buttons, and between them and the divider above. */
    private static final int FOOTER_GAP = 8;
    /** Width of the Done button, and of Delete zone. */
    private static final int DONE_WIDTH = 72;
    private static final int DELETE_ZONE_WIDTH = 104;
    /** Widest the drawer gets, and the room it leaves for the game on a narrower screen. */
    private static final int DRAWER_WIDTH = 236;
    private static final int GAME_ROOM = 24;
    /** Inset of the list from the drawer's right edge, the gap between its rows, and the space below it. */
    private static final int LIST_RIGHT = 4;
    private static final int ROW_GAP = 2;
    private static final int LIST_BOTTOM_GAP = 2;
    /** Longest name a zone may get. */
    private static final int NAME_MAX_LENGTH = 48;
    /** The two Center buttons: the gap between them side by side, and the room their labels need beside the text. */
    private static final int CENTER_GAP = 4;
    private static final int CENTER_LABEL_ROOM = 6;
    /** Rows of the Center buttons: side by side; else stacked, each row with its button's top. */
    private static final int CENTER_ROW = 24;
    private static final int STACKED_FIRST_ROW = 22;
    private static final int STACKED_FIRST_Y = 3;
    private static final int STACKED_SECOND_ROW = 21;
    private static final int STACKED_SECOND_Y = 1;
    /** Space below the size line; the gap kept between the size and the volume on one line, and inset of their room. */
    private static final int SIZE_LINE_BOTTOM = 2;
    private static final int SIZE_VOLUME_GAP = 8;
    private static final int SIZE_ROOM_INSET = 4;
    /** Gap between a number field's label and its spinner, and the room above and below a wrapped label. */
    private static final int FIELD_LABEL_GAP = 8;
    private static final int FIELD_TEXT_PAD = 7;
    /** The dot beside the zone's name: its size and how far below the name's top it sits. */
    private static final int TITLE_DOT = 6;
    private static final int TITLE_DOT_Y = 1;

    private final Zone zone;
    /** The Delete button, which takes a second press. */
    private final ConfirmDelete<Zone> confirmDelete = new ConfirmDelete<>();
    private int dx, dw;
    private int titleX;
    /** Lines the zone's name takes at the top; the list below moves down when it wraps further while typing. */
    private int titleLines;

    public ZoneEditScreen(Screen parent, Zone zone) {
        super(Component.translatable("filtercore.zone.title"), parent);
        this.zone = zone;
    }

    @Override
    protected void init() {
        if (zone == null) {
            onClose();
            return;
        }
        dw = Math.min(width - GAME_ROOM, DRAWER_WIDTH);
        dx = width - dw;

        // Back is centered on the first line of the name.
        FlatButton back = backButton(dx + PAD, TITLE_TOP - (SMALL_BUTTON_HEIGHT - textHeight(1)) / 2);
        titleX = back.getX() + back.getWidth() + TITLE_GAP;

        titleLines = titleLines();
        addPanel(dx + PAD, panelTop(), dw - PAD - LIST_RIGHT, panelHeight(), ROW_GAP);
        int w = panel.contentWidth();
        List<Row> rows = new ArrayList<>();

        rows.add(sectionRow(Theme.caps("filtercore.zone.name")));
        TextField name = new TextField(font, 0, 0, w, COMPACT_HEIGHT, Component.translatable("filtercore.zone.name"));
        name.setMaxLength(NAME_MAX_LENGTH);
        name.setValue(zone.name);
        name.setResponder(s -> {
            zone.name = s;
            CoreConfig.unsaved(CoreConfig::changed); // written when the screen closes, not once per character
        });
        rows.add(new Row(FIELD_ROW, (g, x, y, rw, h, hovered) -> {}).add(name, 0));

        rows.add(sectionRow(Theme.caps("filtercore.zone.position")));
        rows.add(fieldRow("filtercore.zone.center_x", null, zone.x, -COORD_LIMIT, COORD_LIMIT, v -> zone.x = v));
        rows.add(fieldRow("filtercore.zone.bottom_y", null, zone.y, -COORD_LIMIT, COORD_LIMIT, v -> zone.y = v));
        rows.add(fieldRow("filtercore.zone.center_z", null, zone.z, -COORD_LIMIT, COORD_LIMIT, v -> zone.z = v));
        // Side by side when both labels fit, otherwise one above the other at full width.
        Component onMe = Component.translatable("filtercore.zone.center_on_me");
        Component onTarget = Component.translatable("filtercore.zone.center_on_crosshair");
        int half = (w - CENTER_GAP) / 2;
        boolean stacked = Math.max(font.width(onMe), font.width(onTarget)) + CENTER_LABEL_ROOM > half;
        int buttonWidth = stacked ? w : half;
        FlatButton meButton = new FlatButton(Style.SECONDARY, onMe, 0, 0, buttonWidth, COMPACT_HEIGHT, () -> {
            if (minecraft.player == null) return;
            BlockPos feet = minecraft.player.blockPosition();
            moveTo(feet.getX(), feet.getY(), feet.getZ());
        }).tooltip(Component.translatable("filtercore.zone.center_on_me.tooltip"));
        FlatButton targetButton = active(new FlatButton(Style.SECONDARY, onTarget, 0, 0, buttonWidth, COMPACT_HEIGHT,
            () -> GameWorld.targetedBlock().ifPresent(pos -> moveTo(pos.getX(), pos.getY() - zone.height / 2, pos.getZ())))
            .tooltip(Component.translatable("filtercore.zone.center_on_crosshair.tooltip")), GameWorld.targetedBlock().isPresent());
        if (stacked) {
            rows.add(new Row(STACKED_FIRST_ROW, (g, x, y, rw, h, hovered) -> {}).add(meButton, 0, STACKED_FIRST_Y));
            rows.add(new Row(STACKED_SECOND_ROW, (g, x, y, rw, h, hovered) -> {}).add(targetButton, 0, STACKED_SECOND_Y));
        } else {
            rows.add(new Row(CENTER_ROW, (g, x, y, rw, h, hovered) -> {}).add(meButton, 0).add(targetButton, w - half));
        }

        // Read each frame so they follow the fields below while typing. The volume goes on the right, or below the
        // size when they don't fit on one line.
        rows.add(new Row(() -> {
            List<FormattedCharSequence> lines = sizeLines(w);
            return SECTION_TEXT_Y + textHeight(lines == null ? 1 : lines.size()) + SIZE_LINE_BOTTOM;
        }, (g, x, y, rw, h, hovered) -> {
            List<FormattedCharSequence> lines = sizeLines(rw);
            if (lines != null) {
                drawLines(g, lines, x + SECTION_TEXT_X, y + SECTION_TEXT_Y, Theme.TEXT_DIM);
                return;
            }
            Theme.text(g, font, sizeLabel(), x + SECTION_TEXT_X, y + SECTION_TEXT_Y, Theme.TEXT_FAINT);
            String volume = volumeText(zone);
            Theme.text(g, font, volume, x + rw - SECTION_TEXT_X - font.width(volume), y + SECTION_TEXT_Y, Theme.TEXT_DIM);
        }));
        rows.add(fieldRow("filtercore.zone.side1", () -> direction(true), zone.width, Zone.MIN_SIZE, Zone.MAX_SIZE, v -> zone.width = v));
        rows.add(fieldRow("filtercore.zone.height", null, zone.height, Zone.MIN_SIZE, Zone.MAX_SIZE, v -> zone.height = v));
        rows.add(fieldRow("filtercore.zone.side2", () -> direction(false), zone.length, Zone.MIN_SIZE, Zone.MAX_SIZE, v -> zone.length = v));

        List<KindMenu> kinds = ModuleRegistries.KINDS.all();
        List<KindGroups.Group> groups = KindGroups.of(kinds, zone::on, zone::off);
        rows.add(sectionRow(Theme.caps("filtercore.zone.hides", KindGroups.count(groups))));
        if (!zone.hasEntries()) {
            rows.add(hintRow(Component.translatable("filtercore.zone.hides_nothing"), w));
        }
        for (KindGroups.Group group : groups) {
            FilterKind kind = group.menu().kind();
            if (KindGroups.showNames(kinds)) rows.add(kindRow(group.menu()));
            for (String entry : group.entries()) {
                String entryName = group.menu().entryName(entry);
                rows.add(entryRow(entryName, entry, group.menu().entryColor(entry), false,
                    () -> zone.on(kind).contains(entry), on -> CoreConfig.setZoneEntryOn(zone, kind, entry, on),
                    () -> CoreConfig.setHiddenInZone(zone, kind, entry, false), null,
                    modeButton(kind, entryName, to -> Scan.moveInZone(zone, kind, entry, to))));
            }
        }
        setRows(rows);

        int footerY = footerTop();
        boolean confirming = confirmDelete.isArmed(zone);
        button(Style.DANGER, Component.translatable(confirming ? "filtercore.zone.delete_confirm" : "filtercore.zone.delete"),
            dx + PAD, footerY, DELETE_ZONE_WIDTH, BUTTON_HEIGHT, () -> {
                if (confirmDelete.press(zone, () -> CoreConfig.deleteZone(zone))) onClose();
                else refresh();
            }).selected(confirming).tooltip(Component.translatable("filtercore.zone.delete.tooltip"));
        button(Style.PRIMARY, Component.translatable("gui.done"), dx + dw - PAD - DONE_WIDTH, footerY, DONE_WIDTH, BUTTON_HEIGHT, this::onClose);
    }

    /** Top of the list, below the zone's name. */
    private int panelTop() {
        return TITLE_TOP + textHeight(titleLines) + LIST_GAP;
    }

    /** Height of the list, down to just above the footer divider. */
    private int panelHeight() {
        return footerDividerY() - LIST_BOTTOM_GAP - panelTop();
    }

    /** Top of the Delete zone and Done buttons. */
    private int footerTop() {
        return height - FOOTER_GAP - BUTTON_HEIGHT;
    }

    private int footerDividerY() {
        return footerTop() - FOOTER_GAP;
    }

    private int titleWidth() {
        return width - PAD - (titleX + TITLE_TEXT_X);
    }

    private int titleLines() {
        return wrap(zone.name, titleWidth()).size();
    }

    private String sizeLabel() {
        return Theme.caps("filtercore.zone.size", zone.sizeText());
    }

    /**
     * The size and volume shown above the size fields: null when both fit on one line in [width] px, otherwise the
     * size and then the volume, each wrapped onto lines of their own.
     */
    private List<FormattedCharSequence> sizeLines(int width) {
        String size = sizeLabel();
        String volume = volumeText(zone);
        int room = width - SIZE_ROOM_INSET;
        if (font.width(size) + SIZE_VOLUME_GAP + font.width(volume) <= room) return null;
        List<FormattedCharSequence> lines = new ArrayList<>(wrap(colored(size, Theme.TEXT_FAINT), room));
        lines.addAll(wrap(colored(volume, Theme.TEXT_DIM), room));
        return lines;
    }

    /** "220 blocks affected". */
    public static String volumeText(Zone zone) {
        return Component.translatable(zone.volume() == 1 ? "filtercore.zone.volume_one" : "filtercore.zone.volume",
            Zone.formatCount(zone.volume())).getString();
    }

    /**
     * Which way Side 1 (X, [alongX]) or Side 2 (Z) runs from where the player faces: left–right or front–back.
     * Facing diagonally counts as facing the nearer axis.
     */
    private String direction(boolean alongX) {
        if (minecraft.player == null) return "";
        double yaw = Math.toRadians(minecraft.player.getYRot());
        boolean facingAlongZ = Math.abs(Math.cos(yaw)) >= Math.abs(Math.sin(yaw));
        boolean leftRight = alongX == facingAlongZ;
        return Component.translatable(leftRight ? "filtercore.zone.dir.left_right" : "filtercore.zone.dir.front_back").getString();
    }

    /**
     * A labelled number field with − and + buttons; [field] receives valid values and the zone is saved. [hint], if
     * given, is drawn faintly after the label and read every frame.
     */
    private Row fieldRow(String key, Supplier<String> hint, int value, int min, int max, IntConsumer field) {
        int w = panel.contentWidth();
        Component label = Component.translatable(key);
        Component tooltip = Component.translatable(key + ".tooltip", Zone.MIN_SIZE, Zone.MAX_SIZE);
        // Label and hint wrap left of the spinner; the row grows to fit them.
        int room = w - SPINNER_WIDTH - FIELD_LABEL_GAP;
        Supplier<List<FormattedCharSequence>> lines = () -> {
            Component text = colored(label.getString(), Theme.TEXT_DIM);
            if (hint != null) text = Component.empty().append(text).append(" ").append(colored(hint.get(), Theme.TEXT_FAINT));
            return wrap(text, room);
        };
        Row row = new Row(() -> Math.max(FIELD_ROW, textHeight(lines.get().size()) + 2 * FIELD_TEXT_PAD), (g, x, y, rw, h, hovered) -> {
            List<FormattedCharSequence> shown = lines.get();
            drawLines(g, shown, x + SECTION_TEXT_X, y + (h - textHeight(shown.size())) / 2, Theme.TEXT_DIM);
        });
        row.tooltip(tooltip);
        spinner(row, w - SPINNER_WIDTH, value, min, max, tooltip, v -> {
            field.accept(v);
            CoreConfig.zoneEditedByHand(zone);
        });
        return row;
    }

    private void moveTo(int x, int y, int z) {
        zone.x = x;
        zone.y = y;
        zone.z = z;
        CoreConfig.zoneEditedByHand(zone);
        refreshNextTick(); // show the new values in the fields
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(dx, 0, width, height, Theme.WINDOW);
        g.fill(dx, 0, dx + 1, height, Theme.DIVIDER);
        int dividerY = footerDividerY();
        g.fill(dx + PAD, dividerY, width - PAD, dividerY + 1, Theme.DIVIDER);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        ZoneRenderer.updateOutline(o -> o.withHighlighted(zone));
        super.render(g, mouseX, mouseY, partialTick);
        if (zone == null) return;
        int y = TITLE_TOP;
        int color = ZoneColors.of(zone);
        Theme.dot(g, titleX, y + TITLE_DOT_Y, TITLE_DOT, color);
        List<FormattedCharSequence> name = wrap(zone.name, titleWidth());
        drawLines(g, name, titleX + TITLE_TEXT_X, y, color);
        if (name.size() != titleLines) { // the name was edited onto more or fewer lines
            titleLines = name.size();
            panel.setBounds(panelTop(), panelHeight());
        }
    }
}
