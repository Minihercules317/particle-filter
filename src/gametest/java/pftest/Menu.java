package pftest;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import particlefilter.gui.ParticleFilterScreen;
import particlefilter.gui.widget.Slider;
import particlefilter.gui.widget.TextField;
import particlefilter.gui.widget.Toggle;
import particlefilter.scan.ParticleScan;
import particlefilter.scan.ResultTree;
import pftest.mixin.MouseHandlerAccess;

import java.util.ArrayList;
import java.util.List;

import static pftest.Game.MC;

/** Uses the open screen the way a player does: clicks, drags and keys, sent where the mouse and keyboard would send them. */
final class Menu {

    private Menu() {}

    /** Opens the menu on the page with id [page]. */
    static void open(String page) {
        Game.run(() -> MC.setScreen(new ParticleFilterScreen(null, page)));
        Game.ticks(2);
    }

    static void close() {
        Game.run(() -> MC.setScreen(null));
        Game.ticks(1);
    }

    /** Every widget of [type] on the screen, in the order they were added, lists included. */
    static <T extends AbstractWidget> List<T> widgets(Class<T> type) {
        return Game.get(() -> {
            List<T> found = new ArrayList<>();
            if (MC.screen != null) collect(MC.screen, type, found);
            return found;
        });
    }

    private static <T> void collect(ContainerEventHandler parent, Class<T> type, List<T> found) {
        for (GuiEventListener child : parent.children()) {
            if (type.isInstance(child)) found.add(type.cast(child));
            if (child instanceof ContainerEventHandler container) collect(container, type, found);
        }
    }

    /** The button or switch labelled with the language key [key]. */
    static AbstractWidget labelled(String key) {
        String label = Component.translatable(key).getString();
        return widgets(AbstractWidget.class).stream().filter(w -> w.getMessage().getString().equals(label)).findFirst()
            .orElseThrow(() -> new AssertionError("Nothing on the screen is labelled " + label));
    }

    static void click(AbstractWidget widget) {
        click(widget.getX() + widget.getWidth() / 2.0, widget.getY() + widget.getHeight() / 2.0);
    }

    static void click(double x, double y) {
        moveMouse(x, y);
        press(x, y);
        release(x, y);
        Game.ticks(2);
    }

    static void press(double x, double y) {
        Game.run(() -> MC.screen.mouseClicked(x, y, 0));
    }

    static void drag(double fromX, double fromY, double x, double y) {
        Game.run(() -> MC.screen.mouseDragged(x, y, 0, x - fromX, y - fromY));
    }

    static void release(double x, double y) {
        Game.run(() -> MC.screen.mouseReleased(x, y, 0));
    }

    /** Moves the mouse there and lets the screen draw, so what is under it counts as hovered. */
    static void moveMouse(double x, double y) {
        Game.run(() -> {
            double scale = MC.getWindow().getGuiScale();
            ((MouseHandlerAccess) MC.mouseHandler).pftest$setX(x * scale);
            ((MouseHandlerAccess) MC.mouseHandler).pftest$setY(y * scale);
        });
        Game.ticks(2);
    }

    static void key(int key) {
        Game.run(() -> MC.screen.keyPressed(key, 0, 0));
        Game.ticks(2);
    }

    /** Types [text] with a pause after each character, as a person does, so the screen ticks in between. */
    static void type(String text) {
        for (char c : text.toCharArray()) {
            Game.run(() -> MC.screen.charTyped(c, 0));
            Game.ticks(2);
        }
    }

    /** Where the middle of [slider]'s knob is when it shows [value], from [min] to [max]. */
    static double knobX(Slider slider, int value, int min, int max) {
        return slider.getX() + 4 + (slider.getWidth() - 8) * (value - min) / (double) (max - min);
    }

    static double middleY(AbstractWidget widget) {
        return widget.getY() + widget.getHeight() / 2.0;
    }

    static List<TextField> fields() {
        return widgets(TextField.class);
    }

    static Screen screen() {
        return Game.get(() -> MC.screen);
    }

    // ---------------------------------------------------------------- The Scan page's rows

    /** The folders and particles the Scan page shows while mod folders are open and the folders in them closed. */
    private static List<ResultTree.Node> rows() {
        return Game.get(() -> {
            List<ResultTree.Node> rows = new ArrayList<>();
            for (ResultTree.Node top : tree()) {
                rows.add(top);
                rows.addAll(top.children);
            }
            return rows;
        });
    }

    static List<ResultTree.Node> tree() {
        return ResultTree.build(ParticleScan.results().stream().map(r -> new ResultTree.Item(r.particle(), r.count(), r.allHidden())).toList());
    }

    /** The Here switch of the row named [name]: a particle's id, or a mod's namespace for its folder. */
    static Toggle here(String name) {
        return columnSwitch("particlefilter.scan.col_zone", name);
    }

    static Toggle everywhere(String name) {
        return columnSwitch("particlefilter.scan.col_everywhere", name);
    }

    private static Toggle columnSwitch(String column, String name) {
        String label = Component.translatable(column).getString();
        List<Toggle> switches = widgets(Toggle.class).stream().filter(t -> t.getMessage().getString().equals(label)).toList();
        List<ResultTree.Node> rows = rows().stream().filter(n -> !n.rules.isEmpty()).toList();
        Check.equal("switches in the " + label + " column", rows.size(), switches.size());
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).name.equals(name)) return switches.get(i);
        throw new AssertionError("The scan didn't list " + name + " but " + rows);
    }

    /** How a switch shows: "on", "partly on" or "off", with "locked" added while it can't be used. */
    static String state(Toggle toggle) {
        String state = toggle.value() ? "on" : toggle.isPartial() ? "partly on" : "off";
        return toggle.active ? state : state + ", locked";
    }
}
