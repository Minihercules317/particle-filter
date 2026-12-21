package pftest;

import filtercore.config.CoreConfig;
import filtercore.config.Zone;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import particlefilter.filter.ParticlePattern;
import filtercore.gui.page.ScanPage;
import filtercore.scan.Scan;
import filtercore.scan.ScanSettings;

import java.util.List;

import static pftest.Runner.test;
import static pftest.Spots.A;
import static pftest.Spots.B;
import static pftest.Spots.C;
import static pftest.Spots.SECOND;
import static pftest.Spots.scan;
import static pftest.Spots.spawn;

/** The Scan page's Here switches and the zones they make. */
final class HereTests {

    private static final String SMOKE = "minecraft:smoke";
    private static final String FLAME = "minecraft:flame";
    private static final String MINECRAFT = "minecraft";

    private HereTests() {}

    private static int zones() {
        return Game.get(() -> CoreConfig.zonesHere().size());
    }

    /** The zone containing [pos], or null. */
    private static Zone zoneAt(BlockPos pos) {
        return Game.get(() -> CoreConfig.zonesHere().stream().filter(z -> z.contains(pos)).findFirst().orElse(null));
    }

    /** A zone around [pos] hiding [entries], as if made before the scan. */
    private static Zone olderZone(BlockPos pos, String... entries) {
        return Game.get(() -> {
            Zone zone = CoreConfig.createZone(pos.getX() - 1, pos.getY() - 1, pos.getZ() - 1, 3, 3, 3);
            for (String entry : entries) CoreConfig.setHiddenInZone(zone, ParticlePattern.KIND, entry, true);
            return zone;
        });
    }

    private static String here(String name) {
        return Menu.state(Menu.here(name));
    }

    static void register() {
        test("Here hides each source in its own zone and nowhere else", () -> {
            scan(spawn(ParticleTypes.SMOKE, A, 10), spawn(ParticleTypes.SMOKE, B, 5));
            Menu.open(ScanPage.ID);
            Menu.click(Menu.here(SMOKE));
            Check.equal("zones", 2, zones());
            Check.equal("smoke's switch", "on", here(SMOKE));
            Check.that("smoke still appears at a source", Game.hides(ParticleTypes.SMOKE, A) && Game.hides(ParticleTypes.SMOKE, B));
            Check.that("smoke is hidden away from the sources", !Game.hides(ParticleTypes.SMOKE, C));
            Check.that("flame is hidden too", !Game.hides(ParticleTypes.FLAME, A));
            Menu.click(Menu.here(SMOKE));
            Check.equal("zones after switching it off", 0, zones());
        });

        test("a deleted Here zone stays gone while others refit, until Here is switched on again", () -> {
            scan(spawn(ParticleTypes.SMOKE, A, 10), spawn(ParticleTypes.SMOKE, B, 5), spawn(ParticleTypes.FLAME, C, 3));
            Menu.open(ScanPage.ID);
            Menu.click(Menu.here(SMOKE));
            Game.run(() -> CoreConfig.deleteZone(zoneAt(B)));
            for (int i = 0; i < 3; i++) {
                Menu.open(ScanPage.ID);
                Menu.click(Menu.here(FLAME));
                Check.that("the deleted zone came back at refit " + (i + 1), !Game.hides(ParticleTypes.SMOKE, B));
            }
            Check.that("the zone left alone is gone", Game.hides(ParticleTypes.SMOKE, A));
            Menu.click(Menu.here(SMOKE));
            if (!Menu.here(SMOKE).value()) Menu.click(Menu.here(SMOKE));
            Check.that("switching Here on didn't bring every zone back", Game.hides(ParticleTypes.SMOKE, A) && Game.hides(ParticleTypes.SMOKE, B));
        });

        test("an entry switched off in one Here zone stays off while others refit", () -> {
            scan(spawn(ParticleTypes.SMOKE, A, 10), spawn(ParticleTypes.SMOKE, B, 5), spawn(ParticleTypes.FLAME, C, 3));
            Menu.open(ScanPage.ID);
            Menu.click(Menu.here(SMOKE));
            Game.run(() -> CoreConfig.setZoneEntryOn(zoneAt(B), ParticlePattern.KIND, SMOKE, false));
            Menu.open(ScanPage.ID);
            Menu.click(Menu.here(FLAME));
            Menu.click(Menu.here(FLAME));
            Check.that("smoke is hidden again where it was switched off", !Game.hides(ParticleTypes.SMOKE, B));
            Check.that("smoke appears where it was left on", Game.hides(ParticleTypes.SMOKE, A));
        });

        test("a folder's Here switch hides everything in it as one rule", () -> {
            scan(spawn(ParticleTypes.SMOKE, A, 10), spawn(ParticleTypes.FLAME, B, 5));
            Menu.open(ScanPage.ID);
            Menu.click(Menu.here(MINECRAFT));
            Check.equal("the folder's switch", "on", here(MINECRAFT));
            Check.equal("smoke's switch", "on, locked", here(SMOKE));
            Check.that("a particle still appears", Game.hides(ParticleTypes.SMOKE, A) && Game.hides(ParticleTypes.FLAME, B));
            Menu.click(Menu.here(MINECRAFT));
            Check.equal("zones after switching it off", 0, zones());
        });

        test("a zone edited by hand keeps its size, and Here doesn't double it", () -> {
            scan(spawn(ParticleTypes.SMOKE, A, 10), spawn(ParticleTypes.SMOKE, B, 5));
            Menu.open(ScanPage.ID);
            Menu.click(Menu.here(SMOKE));
            Zone edited = zoneAt(A);
            Game.run(() -> {
                Scan.stopFitting(edited); // as the zone editor does
                edited.width = 5;
                CoreConfig.deleteZone(zoneAt(B));
            });
            Menu.open(ScanPage.ID);
            Check.equal("smoke's switch", "partly on", here(SMOKE));
            Menu.click(Menu.here(SMOKE));
            Check.equal("zones", 2, zones());
            Check.equal("the edited zone's width", 5, edited.width);
            Check.that("smoke still appears at a source", Game.hides(ParticleTypes.SMOKE, A) && Game.hides(ParticleTypes.SMOKE, B));
        });

        test("Grow to fit covers spots just outside a zone", () -> {
            Zone older = olderZone(A, SMOKE);
            Game.standOn(SECOND);
            scan(spawn(ParticleTypes.SMOKE, A, 5), spawn(ParticleTypes.SMOKE, A.east(3), 5));
            Menu.open(ScanPage.ID);
            Menu.click(Menu.labelled("particlefilter.grow"));
            Check.equal("the zone's width", 5, older.width);
            Check.that("smoke still appears there", Game.hides(ParticleTypes.SMOKE, A.east(3)));
        });

        test("a click on a folder closes it and another opens it", () -> {
            scan(spawn(ParticleTypes.SMOKE, A, 10), spawn(ParticleTypes.FLAME, B, 5));
            Menu.open(ScanPage.ID);
            var folder = Menu.here(MINECRAFT);
            double x = folder.getX() - 150, y = Menu.middleY(folder);
            int open = Menu.widgets(filtercore.gui.widget.Toggle.class).size();
            Menu.click(x, y);
            Check.equal("switches while it is closed", 2, Menu.widgets(filtercore.gui.widget.Toggle.class).size());
            Menu.click(x, y);
            Check.equal("switches once it is open again", open, Menu.widgets(filtercore.gui.widget.Toggle.class).size());
        });

        // ---- an older zone covers one source only

        test("Here reads partly on while an older zone hides only one source, and covers the rest when pressed", () -> {
            olderZone(A, SMOKE);
            Game.standOn(SECOND);
            scan(spawn(ParticleTypes.SMOKE, A, 10), spawn(ParticleTypes.SMOKE, B, 5));
            Menu.open(ScanPage.ID);
            Check.equal("smoke's switch", "partly on", here(SMOKE));
            Menu.click(Menu.here(SMOKE));
            Check.equal("smoke's switch once pressed", "on", here(SMOKE));
            Check.that("smoke still appears at a source", Game.hides(ParticleTypes.SMOKE, A) && Game.hides(ParticleTypes.SMOKE, B));
            Check.equal("zones (the older one isn't doubled)", 2, zones());
        });

        test("Here off then on again covers the source an older zone used to hide", () -> {
            olderZone(A, SMOKE);
            Game.standOn(SECOND);
            scan(spawn(ParticleTypes.SMOKE, A, 10), spawn(ParticleTypes.SMOKE, B, 5));
            Menu.open(ScanPage.ID);
            if (!Menu.here(SMOKE).value()) Menu.click(Menu.here(SMOKE));
            Menu.click(Menu.here(SMOKE));
            Check.that("smoke is hidden after switching it off", !Game.hides(ParticleTypes.SMOKE, A) && !Game.hides(ParticleTypes.SMOKE, B));
            Menu.click(Menu.here(SMOKE));
            Check.equal("smoke's switch", "on", here(SMOKE));
            Check.that("smoke appears at the new source", Game.hides(ParticleTypes.SMOKE, B));
            Check.that("smoke appears where the older zone hid it", Game.hides(ParticleTypes.SMOKE, A));
        });

        test("an entry deleted from an older zone stays gone while others refit", () -> {
            Zone older = olderZone(A, SMOKE);
            Game.standOn(SECOND);
            scan(spawn(ParticleTypes.SMOKE, A, 10), spawn(ParticleTypes.SMOKE, B, 5), spawn(ParticleTypes.FLAME, C, 3));
            Menu.open(ScanPage.ID);
            if (!Menu.here(SMOKE).value()) Menu.click(Menu.here(SMOKE));
            Game.run(() -> CoreConfig.setHiddenInZone(older, ParticlePattern.KIND, SMOKE, false));
            Menu.open(ScanPage.ID);
            Menu.click(Menu.here(FLAME));
            Check.that("smoke is hidden again where its entry was deleted", !Game.hides(ParticleTypes.SMOKE, A));
            Check.that("smoke appears at its other source", Game.hides(ParticleTypes.SMOKE, B));
        });

        test("a folder's Here switch works when an older zone already has its rule", () -> {
            olderZone(A, "minecraft:*");
            Game.standOn(SECOND);
            scan(spawn(ParticleTypes.SMOKE, A, 10), spawn(ParticleTypes.FLAME, B, 5));
            Menu.open(ScanPage.ID);
            Check.equal("the folder's switch", "partly on", here(MINECRAFT));
            int planned = Game.get(() -> Scan.hereZoneCount(Menu.tree().stream().filter(n -> n.name.equals(MINECRAFT)).findFirst().orElseThrow()));
            Menu.click(Menu.here(MINECRAFT));
            Check.equal("the folder's switch once pressed", "on", here(MINECRAFT));
            Check.that("flame still appears", Game.hides(ParticleTypes.FLAME, B));
            Check.equal("zones, as the count beside the switch said", planned, zones());
        });

        // ---- more sources than Here makes zones for

        test("Here doesn't call a particle hidden because of a zone far from it", () -> {
            Game.run(() -> ScanSettings.setMaxZones(1));
            scan(spawn(ParticleTypes.SMOKE, A, 10), spawn(ParticleTypes.FLAME, B, 5));
            Menu.open(ScanPage.ID);
            Menu.click(Menu.here(MINECRAFT));
            Check.that("flame is hidden, so this doesn't test anything", !Game.hides(ParticleTypes.FLAME, B));
            Check.equal("flame's switch", "off", here(FLAME));
            Check.equal("the folder's switch", "partly on", here(MINECRAFT));
            Menu.click(Menu.here(FLAME));
            Check.that("flame's own switch doesn't hide it", Game.hides(ParticleTypes.FLAME, B));
            Check.that("smoke came back", Game.hides(ParticleTypes.SMOKE, A));
        });

        test("a partly on folder with nothing left to cover switches off", () -> {
            Game.run(() -> ScanSettings.setMaxZones(1));
            scan(spawn(ParticleTypes.SMOKE, A, 10), spawn(ParticleTypes.FLAME, B, 5));
            Menu.open(ScanPage.ID);
            Menu.click(Menu.here(MINECRAFT));
            Menu.click(Menu.here(MINECRAFT));
            Check.equal("zones", 0, zones());
            Check.equal("the folder's switch", "off", here(MINECRAFT));
        });
    }
}
