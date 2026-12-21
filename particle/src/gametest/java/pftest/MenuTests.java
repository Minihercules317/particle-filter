package pftest;

import filtercore.api.MenuPage;
import filtercore.api.ModuleRegistries;
import filtercore.api.SettingSwitch;
import filtercore.config.CoreConfig;
import filtercore.config.Zone;
import filtercore.gui.GuideScreen;
import filtercore.gui.BaseScreen;
import filtercore.gui.FilterMenuScreen;
import filtercore.gui.SettingsScreen;
import filtercore.gui.ZoneEditScreen;
import filtercore.gui.page.HiddenPage;
import filtercore.gui.page.ZonesPage;
import filtercore.gui.widget.ScrollPanel;
import net.minecraft.client.gui.components.AbstractWidget;
import filtercore.gui.widget.Slider;
import filtercore.gui.widget.TextField;
import net.minecraft.core.particles.ParticleTypes;
import org.lwjgl.glfw.GLFW;
import particlefilter.filter.ParticlePattern;
import filtercore.gui.page.ScanPage;
import filtercore.scan.Scan;
import filtercore.scan.ScanSettings;

import java.util.List;

import static pftest.Game.MC;
import static pftest.Runner.test;
import static pftest.Spots.A;
import static pftest.Spots.B;
import static pftest.Spots.scan;
import static pftest.Spots.spawn;

/** The menu's controls and window. */
final class MenuTests {

    private MenuTests() {}

    private static Slider radius() {
        return Menu.widgets(Slider.class).get(0);
    }

    private static Slider merge() {
        return Menu.widgets(Slider.class).get(1);
    }

    /** Presses [slider]'s knob at [from] and drags it to [to] without letting go; returns where the mouse is. */
    private static double grab(Slider slider, int from, int to, int min, int max) {
        double start = Menu.knobX(slider, from, min, max), end = Menu.knobX(slider, to, min, max);
        Menu.moveMouse(start, Menu.middleY(slider));
        Menu.press(start, Menu.middleY(slider));
        Menu.drag(start, Menu.middleY(slider), end, Menu.middleY(slider));
        Check.equal("the slider while dragging", to, Game.get(slider::intValue));
        return end;
    }

    /**
     * Opens [where] with [open], presses the first button labelled [deleteKey] and checks that it now asks to
     * [confirmKey] with the zone still there, then presses again and checks that [zonesLeft] zones are left.
     */
    private static void confirmDelete(String where, Runnable open, String deleteKey, String confirmKey, int zonesLeft) {
        open.run();
        Game.ticks(2);
        int before = Game.get(() -> CoreConfig.zones().size());
        Menu.click(Menu.labelled(deleteKey));
        Game.ticks(2);
        Check.equal(where + ": zones after the first press", before, Game.get(() -> CoreConfig.zones().size()));
        Menu.click(Menu.labelled(confirmKey));
        Game.ticks(2);
        Check.equal(where + ": zones after the second press", zonesLeft, Game.get(() -> CoreConfig.zones().size()));
    }

    static void register() {
        // ---- order: the core and Particle Filter each add their own, in no fixed order on Forge

        test("pages, settings and guide sections are in their order whichever mod added them first", () -> {
            Check.equal("the pages", List.of(ScanPage.ID, HiddenPage.ID, ZonesPage.ID),
                Game.get(() -> ModuleRegistries.PAGES.all().stream().map(MenuPage::id).toList()));
            Check.equal("the settings", List.of("filtercore.settings.walk", "filtercore.settings.tracers"),
                Game.get(() -> ModuleRegistries.SETTINGS.all().stream().map(SettingSwitch::key).toList()));
            Check.equal("the guide's sections", List.of("particlefilter.guide.scan", "particlefilter.guide.hide",
                "filtercore.guide.hidden", "filtercore.guide.zones", "filtercore.guide.rules", "particlefilter.guide.keys"),
                Game.get(ModuleRegistries.GUIDE::all));
        });

        // ---- numbers

        test("two digits can be typed into Zone options", () -> {
            scan(spawn(ParticleTypes.SMOKE, A, 10), spawn(ParticleTypes.SMOKE, B, 5));
            Game.run(() -> ScanSettings.setZoneOptionsOpen(true));
            Menu.open(ScanPage.ID);
            Menu.click(Menu.here("minecraft:smoke"));
            TextField distance = Menu.fields().get(1);
            Check.equal("the source distance box", "6", Game.get(distance::getValue));
            Menu.click(distance);
            Menu.key(GLFW.GLFW_KEY_END);
            Menu.key(GLFW.GLFW_KEY_BACKSPACE);
            Menu.type("12");
            Check.equal("source distance", 12, Game.get(ScanSettings::sourceDistance));
            Menu.click(Menu.fields().get(2));
            Menu.key(GLFW.GLFW_KEY_END);
            Menu.key(GLFW.GLFW_KEY_BACKSPACE);
            Menu.type("16");
            Check.equal("most zones", 16, Game.get(ScanSettings::maxZones));
            Check.equal("zones once typed", 2, Game.get(() -> CoreConfig.zonesHere().size()));
        });

        test("a scan ending while a number is typed keeps the box, and the results still show", () -> {
            Menu.open(ScanPage.ID);
            Game.run(Scan::start);
            Game.spawn(ParticleTypes.SMOKE, A, 5);
            Game.ticks(2);
            TextField length = Menu.fields().get(0);
            Menu.click(length);
            Menu.key(GLFW.GLFW_KEY_END);
            Menu.type("0");
            Game.waitFor("the scan to end", 20, () -> !Scan.isRunning());
            Game.ticks(3);
            Check.that("the length box lost its focus", Game.get(() -> MC.screen instanceof BaseScreen screen && screen.isTyping()));
            Check.that("the length box was replaced", Menu.fields().contains(length));
            Check.equal("the length box", "10", Game.get(length::getValue));
            Menu.everywhere("minecraft:smoke"); // fails unless the list shows the scan's results
            Check.that("the scan button is still off", Menu.labelled("particlefilter.scan.button").active);
            Game.run(() -> MC.screen.setFocused(null)); // the player leaves the box
            Game.ticks(3);
            Check.that("the page wasn't rebuilt once the box was left", !Menu.fields().contains(length));
        });

        test("the Zone options step buttons still step", () -> {
            scan(spawn(ParticleTypes.SMOKE, A, 10));
            Game.run(() -> ScanSettings.setZoneOptionsOpen(true));
            Menu.open(ScanPage.ID);
            TextField distance = Menu.fields().get(1);
            Menu.click(distance.getX() + distance.getWidth() + 8, Menu.middleY(distance));
            Menu.click(distance.getX() + distance.getWidth() + 8, Menu.middleY(distance));
            Check.equal("source distance", 8, Game.get(ScanSettings::sourceDistance));
        });

        // ---- sliders

        test("a slider dragged past the end of a scan keeps following the mouse and is applied", () -> {
            Menu.open(ScanPage.ID);
            Game.run(Scan::start);
            Game.ticks(3);
            Slider slider = radius();
            double x = grab(slider, ScanSettings.RADIUS.max(), 10, ScanSettings.RADIUS.min(), ScanSettings.RADIUS.max());
            Game.waitFor("the scan to end", 20, () -> !Scan.isRunning());
            Game.ticks(3);
            double end = Menu.knobX(slider, 20, ScanSettings.RADIUS.min(), ScanSettings.RADIUS.max());
            Menu.drag(x, Menu.middleY(slider), end, Menu.middleY(slider));
            Menu.release(end, Menu.middleY(slider));
            Game.ticks(3);
            Check.equal("radius", 20, Game.get(ScanSettings::scanRadius));
            Check.equal("the slider shown", 20, Game.get(radius()::intValue));
            Check.that("the scan button still says it is scanning", Menu.labelled("particlefilter.scan.button").active);
        });

        test("a slider being dragged is applied when Esc closes the menu", () -> {
            Menu.open(ScanPage.ID);
            grab(radius(), ScanSettings.RADIUS.max(), 10, ScanSettings.RADIUS.min(), ScanSettings.RADIUS.max());
            Menu.key(GLFW.GLFW_KEY_ESCAPE);
            Check.equal("the screen after Esc", null, Menu.screen());
            Check.equal("radius", 10, Game.get(ScanSettings::scanRadius));
            Check.that("the radius wasn't saved", Game.savedConfig().contains("\"scanRadius\": 10"));
        });

        test("the merge slider moves the zones while dragged and is saved when let go", () -> {
            // Boxes of 2 x 1 x 1 sharing one block: half of each, so they merge at 50% and not above.
            scan(spawn(ParticleTypes.SMOKE, A, 5), spawn(ParticleTypes.SMOKE, A.east(), 5),
                spawn(ParticleTypes.FLAME, A.east(), 5), spawn(ParticleTypes.FLAME, A.east(2), 5));
            Game.run(() -> ScanSettings.setZoneOptionsOpen(true));
            Menu.open(ScanPage.ID);
            Menu.click(Menu.here("minecraft:smoke"));
            Menu.click(Menu.here("minecraft:flame"));
            Check.equal("zones at 50%", 1, Game.get(() -> CoreConfig.zonesHere().size()));
            Slider slider = merge();
            double x = grab(slider, 50, 90, ScanSettings.MERGE_PERCENT.min(), ScanSettings.MERGE_PERCENT.max());
            Check.equal("zones while dragging", 2, Game.get(() -> CoreConfig.zonesHere().size()));
            Menu.release(x, Menu.middleY(slider));
            Game.ticks(2);
            Check.that("the percentage wasn't saved", Game.savedConfig().contains("\"mergePercent\": 90"));
        });

        // ---- the window

        test("the window moves, resizes, is saved, and a double click puts it back", () -> {
            Menu.open(ZonesPage.ID);
            Game.run(() -> CoreConfig.setWindow(new CoreConfig.Window(20, 20, 540, 300)));
            Menu.open(ZonesPage.ID);
            // An empty part of the sidebar, between the pages and Active rules.
            Menu.press(60, 130);
            Menu.drag(60, 130, 70, 140);
            Menu.release(70, 140);
            Game.ticks(2);
            Check.equal("the window once moved", new CoreConfig.Window(30, 30, 540, 300), Game.get(CoreConfig::window));
            Menu.press(570, 200);
            Menu.drag(570, 200, 550, 200);
            Menu.release(550, 200);
            Game.ticks(2);
            Check.equal("the window once resized", new CoreConfig.Window(30, 30, 520, 300), Game.get(CoreConfig::window));
            Game.run(() -> {
                for (int i = 0; i < 2; i++) {
                    MC.screen.mouseClicked(70, 140, 0);
                    MC.screen.mouseReleased(70, 140, 0);
                }
            });
            Check.equal("the window after a double click", null, Game.get(CoreConfig::window));
        });

        test("the window pinned at the screen's edge isn't rebuilt while dragged further", () -> {
            Game.run(() -> CoreConfig.setWindow(new CoreConfig.Window(20, 20, 540, 300)));
            Menu.open(ZonesPage.ID);
            // An empty part of the sidebar, dragged far past the left edge: the window stops there.
            Menu.press(60, 130);
            Menu.drag(60, 130, -200, 130);
            Game.ticks(2);
            Check.that("the window didn't reach the screen's left edge (setup)",
                Menu.widgets(AbstractWidget.class).get(0).getX() < 20);
            List<AbstractWidget> before = Menu.widgets(AbstractWidget.class);
            Menu.drag(60, 130, -300, 130);
            Game.ticks(2);
            List<AbstractWidget> after = Menu.widgets(AbstractWidget.class);
            Menu.release(-300, 130);
            Check.that("the screen was built again although the window didn't move", before.size() == after.size()
                && java.util.stream.IntStream.range(0, before.size()).allMatch(i -> before.get(i) == after.get(i)));
        });

        test("a list's control scrolled half out of view isn't hovered from outside the list", () -> {
            Game.run(() -> CoreConfig.batch(() -> net.minecraft.core.registries.BuiltInRegistries.PARTICLE_TYPE.keySet().stream().limit(30)
                .forEach(id -> CoreConfig.setHiddenEverywhere(ParticlePattern.KIND, id.toString(), true))));
            Menu.open(HiddenPage.ID);
            ScrollPanel list = Menu.widgets(ScrollPanel.class).get(0);
            AbstractWidget cut = null;
            for (int amount = 0; amount < 300 && cut == null; amount++) {
                int at = amount;
                Game.run(() -> list.setScrollAmount(at));
                Game.ticks(1);
                cut = Game.get(() -> list.children().stream().map(c -> (AbstractWidget) c)
                    .filter(w -> w.getY() + 1 < list.getY() && w.getY() + w.getHeight() > list.getY() + 1).findFirst().orElse(null));
            }
            Check.that("no control was cut by the list's top edge (setup)", cut != null);
            AbstractWidget widget = cut;
            // Over the part of it above the list, which isn't drawn.
            Menu.moveMouse(widget.getX() + widget.getWidth() / 2.0, widget.getY());
            Check.that("the part of a control scrolled out of the list still counts as hovered", !Game.get(widget::isHovered));
        });

        // ---- deleting a zone takes a second press: the first only turns the button into a confirmation
        test("deleting a zone asks for a second press on the Zones and Hidden pages and in the zone editor", () -> {
            Game.run(() -> {
                CoreConfig.createZone(0, 90, 0, 3, 3, 3);
                Zone listed = CoreConfig.createZone(5, 90, 0, 3, 3, 3);
                CoreConfig.setHiddenInZone(listed, ParticlePattern.KIND, "minecraft:flame", true);
                CoreConfig.createZone(10, 90, 0, 3, 3, 3);
            });
            Check.equal("zones made", 3, Game.get(() -> CoreConfig.zones().size()));
            confirmDelete("the Zones page", () -> Menu.open(ZonesPage.ID), "filtercore.delete", "filtercore.confirm", 2);
            confirmDelete("the Hidden page", () -> Menu.open(HiddenPage.ID), "filtercore.zone.delete", "filtercore.confirm", 1);
            confirmDelete("the zone editor", () -> Game.run(() -> MC.setScreen(new ZoneEditScreen(new FilterMenuScreen(null, ZonesPage.ID),
                CoreConfig.zones().get(0)))), "filtercore.zone.delete", "filtercore.zone.delete_confirm", 0);
            Check.that("the zone editor goes back to the menu after deleting", Game.get(() -> MC.screen instanceof FilterMenuScreen));
        });

        test("every screen draws at the smallest and largest window", () -> {
            scan(spawn(ParticleTypes.SMOKE, A, 10), spawn(ParticleTypes.FLAME, B, 5));
            Game.run(() -> {
                ScanSettings.setZoneOptionsOpen(true);
                CoreConfig.setHiddenEverywhere(ParticlePattern.KIND, "minecraft:lava", true);
                CoreConfig.createZone(0, 100, 0, 3, 3, 3);
            });
            for (CoreConfig.Window window : List.of(new CoreConfig.Window(0, 0, 500, 250), new CoreConfig.Window(0, 0, 640, 360))) {
                Game.run(() -> CoreConfig.setWindow(window));
                for (MenuPage page : ModuleRegistries.PAGES.all()) {
                    Menu.open(page.id());
                    Game.screenshot(page.id() + "-" + window.width());
                }
            }
            Menu.open(ZonesPage.ID);
            Menu.click(Menu.labelled("filtercore.edit"));
            Game.screenshot("zone-editor");
            Game.run(() -> MC.setScreen(new GuideScreen(new FilterMenuScreen(null, null))));
            Game.screenshot("guide");
            Game.run(() -> MC.setScreen(new SettingsScreen(null)));
            Game.screenshot("settings");
            Check.that("a screen closed by itself", Menu.screen() instanceof SettingsScreen);
        });
    }
}
