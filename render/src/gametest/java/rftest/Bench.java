package rftest;

import com.mojang.blaze3d.platform.GlUtil;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import dev.engine_room.flywheel.api.backend.Backend;
import dev.engine_room.flywheel.api.backend.BackendManager;
import filtercore.config.FilterMode;
import filtercore.config.CoreConfig;
import filtercore.config.Zone;
import filtercore.gui.GuideScreen;
import filtercore.gui.FilterMenuScreen;
import filtercore.gui.page.HiddenPage;
import filtercore.gui.page.ScanPage;
import filtercore.scan.ResultTree;
import filtercore.scan.Scan;
import filtercore.api.ScanResult;
import filtercore.scan.ScanSettings;
import filtercore.world.GameWorld;
import net.minecraft.core.BlockPos;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import renderfilter.FlywheelHook;
import renderfilter.FrameStats;
import renderfilter.RenderFilter;
import renderfilter.RenderFreeze;
import renderfilter.RenderKinds;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Builds a void world with a grid of Create water wheels and a few spinning ones, checks that Render Filter hides
 * exactly the wheels inside the zone without changing what they do, then measures frame times with the filter off and
 * on in alternating blocks, for each Flywheel backend. Writes results.txt (and screenshots/) in the run folder, then
 * quits. Gradle properties: -Pblocks=6 (measured blocks per backend, half off, half on), -PblockSeconds=8.
 */
final class Bench {

    /** Stands in for another filter's kind, such as Particle Filter's. */
    private static final filtercore.api.FilterKind OTHER_KIND = new filtercore.api.FilterKind("other", false, false);

    private static final Logger LOGGER = LoggerFactory.getLogger("rfbench");
    private static final long LIMIT_MS = 50 * 60 * 1000;

    /** The grid: SIDE × SIDE small water wheels, every other block, on a stone floor. */
    static final int SIDE = Integer.getInteger("rfbench.side", 24), SPACING = 2, Y = 64;
    static final BlockPos GRID_MIN = new BlockPos(0, Y, 0);
    static final BlockPos GRID_MAX = new BlockPos((SIDE - 1) * SPACING, Y, (SIDE - 1) * SPACING);
    /** Two wheels turned by falling water: one inside the demo zone, one outside. */
    static final BlockPos SPIN_IN = new BlockPos(-8, Y, 12), SPIN_OUT = new BlockPos(-8, Y, 34);
    /** Large water wheels (3×3), a row inside and a row outside the demo zone. */
    static final List<BlockPos> LARGE = List.of(new BlockPos(8, Y + 1, -8), new BlockPos(16, Y + 1, -8),
        new BlockPos(30, Y + 1, -8), new BlockPos(38, Y + 1, -8));
    /** The demo zone: the grid's half with x < 23, the inside spinner and the first two large wheels. */
    static final BlockPos DEMO_A = new BlockPos(-12, Y - 4, -12), DEMO_B = new BlockPos(22, Y + 8, 25);

    /** Run with Sodium + Iris and a shader pack on (-Pshaders=true): Flywheel can't draw, only the renderer path. */
    static final boolean SHADERS = Boolean.getBoolean("rfbench.shaders");

    private static final List<String> OUT = new ArrayList<>();
    private static int failed;

    private Bench() {}

    static void start() {
        daemon("rfbench", Bench::play);
        daemon("rfbench watchdog", () -> {
            Game.sleep(LIMIT_MS);
            OUT.add("BROKEN  the run took longer than " + LIMIT_MS / 60_000 + " minutes");
            finish(2);
        });
    }

    private static void daemon(String name, Runnable body) {
        Thread thread = new Thread(body, name);
        thread.setDaemon(true);
        thread.start();
    }

    private static void play() {
        try {
            Game.waitForTitleScreen();
            Game.openTestWorld("rfbench");
            Game.run(() -> Game.MC.options.hideGui = true);
            String only = System.getProperty("rfbench.only", "");
            boolean all = only.isEmpty();
            boolean wheels = all || only.contains("check") || only.contains("leaving") || only.matches(".*(^|,)perf.*");
            boolean mixed = all || only.contains("mixed") || only.contains("freeze") || only.contains("fly");
            if (mixed) Mixed.build();
            if (wheels) build();
            info("GPU: " + Game.get(GlUtil::getRenderer) + " / " + Game.get(GlUtil::getOpenGLVersion));
            info("Window: " + Game.get(() -> Game.MC.getWindow().getWidth() + "x" + Game.MC.getWindow().getHeight()));
            info("Flywheel backend at start: " + backend());
            if (SHADERS) {
                info("Shader pack: " + Game.get(Bench::shaderPack));
                check("a shader pack is on, so Flywheel is off and Create uses its renderer (setup)", !Game.get(BackendManager::isBackendOn));
            }
            if (all || only.contains("check")) checks();
            if (all || only.matches(".*(^|,)perf.*")) perf();
            if (all || only.matches(".*(^|,)mixed(,.*|$)")) Mixed.checks();
            if (all || only.contains("mixedperf")) Mixed.perf();
            if (only.contains("freeze")) Mixed.freeze(); // prototype; not in a full run
            if (only.contains("fly")) Mixed.fly();
            if (all || only.contains("check") || only.contains("leaving")) leavingChecks(); // last: it leaves the world
        } catch (Throwable t) {
            LOGGER.error("The bench broke", t);
            OUT.add("BROKEN  " + t);
            Game.screenshot("broken");
            finish(2);
        }
        finish(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ The world

    private static void build() {
        Game.server(level -> {
            level.setDayTime(6000);
            BlockState wheel = AllBlocks.WATER_WHEEL.getDefaultState().setValue(DirectionalBlock.FACING, Direction.EAST);
            for (int x = -14; x <= GRID_MAX.getX() + 4; x++) {
                for (int z = -14; z <= GRID_MAX.getZ() + 4; z++) level.setBlock(new BlockPos(x, Y - 3, z), Blocks.STONE.defaultBlockState(), 2);
            }
            for (int i = 0; i < SIDE; i++) {
                for (int j = 0; j < SIDE; j++) level.setBlock(GRID_MIN.offset(i * SPACING, 0, j * SPACING), wheel, 3);
            }
            for (BlockPos at : List.of(SPIN_IN, SPIN_OUT)) {
                level.setBlock(at, wheel, 3);
                // Water falls past the wheel's north side; stone on both sides of the column gives it a downward flow.
                BlockPos column = at.north();
                for (int dy = -2; dy <= 1; dy++) {
                    level.setBlock(column.north().above(dy), Blocks.STONE.defaultBlockState(), 3);
                    level.setBlock(column.east().above(dy), Blocks.STONE.defaultBlockState(), 3);
                    level.setBlock(column.west().above(dy), Blocks.STONE.defaultBlockState(), 3);
                }
                level.setBlock(column.above(), Blocks.WATER.defaultBlockState(), 3);
            }
            BlockState large = AllBlocks.LARGE_WATER_WHEEL.getDefaultState()
                .setValue(net.minecraft.world.level.block.RotatedPillarBlock.AXIS, Direction.Axis.X);
            for (BlockPos at : LARGE) level.setBlock(at, large, 3);
            ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
            // South of the grid's middle, high up, looking north-down over all of it.
            player.teleportTo(level, GRID_MAX.getX() / 2.0, Y + 26, GRID_MAX.getZ() + 16, 180, 42);
        });
        Game.ticks(200); // chunks, meshes and visuals
    }

    // ------------------------------------------------------------------ Checks

    /**
     * The mod list's Config button opens the settings, and leaving the world lets go of it and of every frozen copy
     * (they used to stay in memory until something frozen was drawn in the next world). Last, since it leaves.
     */
    private static void leavingChecks() {
        check("the mod list's Config button opens the settings", Game.get(() -> ModList.get().getModContainerById("renderfilter")
            .flatMap(mod -> mod.getCustomExtension(IConfigScreenFactory.class)).isPresent()));
        if (!SHADERS) setBackend("off");
        RenderFilter.clearZones();
        RenderFilter.addZone(DEMO_A, DEMO_B);
        RenderFilter.setTypes(List.of(), List.of(), List.of("create:water_wheel"));
        RenderFilter.setEnabled(true);
        long replays = Game.get(() -> RenderFreeze.replays);
        Game.ticks(60);
        check("leaving: wheels in the zone were drawn from frozen copies (setup)",
            Game.get(() -> RenderFreeze.holdsAnything() && RenderFreeze.replays > replays));
        Game.run(() -> {
            Game.MC.level.disconnect();
            Game.MC.disconnect();
        });
        Game.waitFor("leaving the world", 60, () -> Game.MC.level == null);
        Game.ticks(5);
        check("leaving: the world and its frozen copies are let go", !Game.get(RenderFreeze::holdsAnything));
    }

    private static void checks() {
        if (SHADERS) {
            shaderChecks();
            shaderSwitchChecks();
            return;
        }
        RenderFilter.clearZones();
        RenderFilter.addZone(DEMO_A, DEMO_B);
        RenderFilter.setEnabled(false);
        Game.ticks(100);
        float inSpeed = serverSpeed(SPIN_IN), outSpeed = serverSpeed(SPIN_OUT);
        float inCapacity = serverCapacity(SPIN_IN);
        info(String.format(Locale.ROOT, "Filter off: spinner speeds in/out %.1f / %.1f RPM, stress capacity in %.1f", inSpeed, outSpeed, inCapacity));
        check("the water-driven wheels turn (setup)", inSpeed != 0 && outSpeed != 0);
        Game.screenshot("1-flywheel-filter-off");

        int inside = Game.get(() -> countLoaded(true)), outside = Game.get(() -> countLoaded(false));
        info("Wheels with block entities inside the demo zone: " + inside + ", outside: " + outside);
        RenderFilter.setEnabled(true);
        Game.ticks(40);
        Game.screenshot("2-flywheel-filter-on");
        int empty = FlywheelHook.hiddenVisuals();
        check("Flywheel: every wheel inside the zone has an empty visual (" + empty + " of " + inside + ")", empty == inside);
        check("Flywheel: no wheel outside the zone was hidden", Game.get(() -> countHidden(false)) == 0);
        functionUnchanged(inSpeed, outSpeed, inCapacity);

        RenderFilter.setEnabled(false);
        Game.ticks(40);
        check("Flywheel: switching off gives every wheel its visual back", FlywheelHook.hiddenVisuals() == 0);
        Game.screenshot("3-flywheel-filter-off-again");

        setBackend("off");
        RenderFilter.setEnabled(true);
        Game.ticks(60);
        long before = RenderFilter.rendererSkips;
        Game.ticks(20);
        long skips = RenderFilter.rendererSkips - before;
        info("Backend off, filter on: renderer draws skipped over 20 ticks: " + skips);
        check("BlockEntityRenderer path: wheels in the zone are skipped", skips > 0);
        Game.screenshot("4-renderer-filter-on");
        functionUnchanged(inSpeed, outSpeed, inCapacity);
        RenderFilter.setEnabled(false);
        Game.ticks(20);
        Game.screenshot("5-renderer-filter-off");
        setBackend("DEFAULT");
        lateWrap();
        savedRules();
        scanChecks();
    }

    /**
     * The player's rules, saved by Filter Core: a zone over the demo area listing both water wheels hides the wheels in
     * it on both drawing paths, Active rules set to Everywhere only shows them again, and deleting the zone shows them.
     */
    private static void savedRules() {
        RenderFilter.clearZones();
        RenderFilter.setEnabled(false);
        Zone zone = Game.get(() -> {
            Zone z = CoreConfig.createZone(DEMO_A.getX(), DEMO_A.getY(), DEMO_A.getZ(),
                DEMO_B.getX() - DEMO_A.getX() + 1, DEMO_B.getY() - DEMO_A.getY() + 1, DEMO_B.getZ() - DEMO_A.getZ() + 1);
            for (String type : RenderFilter.DEFAULT_TYPES) CoreConfig.setHiddenInZone(z, RenderKinds.BLOCK_ENTITY, type, true);
            return z;
        });
        check("saved rules: Filter Core made the zone (setup)", zone != null);
        Game.run(RenderFilter::useSavedRules);
        Game.ticks(60);
        int inside = Game.get(() -> countLoaded(true));
        int empty = FlywheelHook.hiddenVisuals();
        info("Saved zone: wheels with block entities inside: " + inside);
        check("saved rules: every wheel inside the zone has an empty visual (" + empty + " of " + inside + ")", inside > 0 && empty == inside);
        check("saved rules: no wheel outside the zone was hidden", Game.get(() -> countHidden(false)) == 0);
        Game.screenshot("7-saved-zone");

        Game.run(() -> CoreConfig.setMode(FilterMode.EVERYWHERE));
        Game.ticks(40);
        check("saved rules: Active rules without zones gives every wheel its visual back", FlywheelHook.hiddenVisuals() == 0);
        Game.run(() -> CoreConfig.setMode(FilterMode.ALL));
        Game.ticks(40);
        check("saved rules: Active rules with zones hides them again", FlywheelHook.hiddenVisuals() == inside);

        setBackend("off");
        Game.ticks(60);
        long before = RenderFilter.rendererSkips;
        Game.ticks(20);
        check("saved rules: BlockEntityRenderer path skips the wheels in the zone", RenderFilter.rendererSkips > before);
        setBackend("DEFAULT");

        Game.run(() -> CoreConfig.deleteZone(zone));
        Game.ticks(40);
        check("saved rules: deleting the zone gives every wheel its visual back", FlywheelHook.hiddenVisuals() == 0);
        RenderFilter.setEnabled(false);
    }

    /**
     * The Scan page's render rows (step 4.3), looking down at the grid's middle: a scan lists the wheels within its
     * radius (counted with Flywheel on, timed in their renderer with it off), the "All block entities" heading's Here
     * switch hides every wheel in the zones it fits, and a type's Everywhere switch hides it in the whole world.
     */
    private static void scanChecks() {
        RenderFilter.clearZones();
        RenderFilter.setEnabled(false);
        Game.run(RenderFilter::useSavedRules);
        Game.run(() -> {
            ScanSettings.setScanSeconds(2);
            ScanSettings.setScanRadius(SCAN_RADIUS);
        });
        BlockPos aim = GRID_MIN.offset(SIDE / 2 * SPACING, 0, SIDE / 2 * SPACING);
        Game.server(level -> {
            ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
            player.teleportTo(level, aim.getX() + 0.5, Y + 2, aim.getZ() + 0.5, 0, 90); // within reach of the wheel below
        });
        Game.ticks(60);
        check("scan: the crosshair is on a block (setup)", Game.get(() -> GameWorld.targetedBlock().isPresent()));

        ScanResult wheel = scan();
        int near = Game.get(Bench::wheelsNearScan);
        info("Scan around " + Game.get(Scan::target) + ": water wheels within " + SCAN_RADIUS + " blocks: " + near + ", listed: " + describe(wheel));
        check("scan: lists every water wheel within the radius (" + (wheel == null ? 0 : wheel.count()) + " of " + near + ")",
            wheel != null && near > 0 && wheel.count() == near && wheel.hiddenCount() == 0);
        check("scan: lists nothing outside the radius", wheel != null && Game.get(() -> wheel.spawnBlocks().keySet().stream()
            .allMatch(pos -> pos.getCenter().distanceTo(Scan.target().getCenter()) <= SCAN_RADIUS + 0.01)));
        menuScreenshot("8-scan-page");
        ResultTree.Node heading = Game.get(() -> Scan.tree().get(0));
        check("scan: block entities get a heading whose switch hides \"*\" (" + heading.role + " " + heading.rules + ")",
            heading.role == ResultTree.Role.KIND && heading.kind.equals(RenderKinds.BLOCK_ENTITY) && heading.rules.equals(List.of("*")));

        check("scan: block entity rows freeze by default (" + Game.get(() -> Scan.mode(heading).kind().id()) + ")",
            Game.get(() -> Scan.ruleKind(heading)).equals(RenderKinds.FROZEN_BLOCK_ENTITY));
        Game.run(() -> Scan.cycleMode(Scan.tree().get(0)));
        check("scan: the mode button switches a row to Hide", Game.get(() -> Scan.ruleKind(Scan.tree().get(0))).equals(RenderKinds.BLOCK_ENTITY));
        Game.run(() -> Scan.setHere(Scan.tree().get(0), true));
        Game.ticks(60);
        List<Zone> made = Game.get(() -> CoreConfig.zones().stream().filter(z -> z.on(RenderKinds.BLOCK_ENTITY).contains("*")).toList());
        int inMade = Game.get(() -> (int) allWheels().stream().filter(pos -> Game.MC.level.getBlockEntity(pos) != null
            && made.stream().anyMatch(z -> z.contains(pos))).count());
        int empty = FlywheelHook.hiddenVisuals();
        info("Here on \"All block entities\": zones " + made.size() + ", wheels in them " + inMade + ", empty visuals " + empty);
        check("scan: Here on \"All block entities\" makes zones hiding every block entity in them (" + empty + " of " + inMade + ")",
            !made.isEmpty() && inMade >= near && empty == inMade);
        check("scan: the heading's Here switch is on", Game.get(() -> Scan.hereCoverage(Scan.tree().get(0)).state()) == ResultTree.State.ON);
        Game.screenshot("9-scan-here-all-block-entities");
        Game.run(() -> Scan.setHere(Scan.tree().get(0), false));
        Game.ticks(60);
        check("scan: switching it off shows them again", FlywheelHook.hiddenVisuals() == 0);

        // A type switched on in its default mode is frozen: saved as a frozen rule and nothing hidden. With Flywheel
        // on, Create's wheels are drawn by Flywheel, not their renderer, so freezing leaves them as they are.
        ResultTree.Node type = Game.get(() -> find(Scan.tree(), "create:water_wheel"));
        Game.run(() -> Scan.setEverywhere(type, true));
        Game.ticks(60);
        check("scan: Everywhere in Freeze saves a frozen rule (" + Game.get(() -> CoreConfig.hiddenEverywhere(RenderKinds.FROZEN_BLOCK_ENTITY)) + ")",
            Game.get(() -> CoreConfig.hiddenEverywhere(RenderKinds.FROZEN_BLOCK_ENTITY).equals(List.of("create:water_wheel"))
                && CoreConfig.hiddenEverywhere(RenderKinds.BLOCK_ENTITY).isEmpty()));
        check("scan: the saved frozen rule freezes the type and hides nothing (" + FlywheelHook.hiddenVisuals() + " empty visuals)",
            FlywheelHook.hiddenVisuals() == 0 && Game.get(() -> allWheels().stream().filter(pos -> !LARGE.contains(pos)).map(pos -> Game.MC.level.getBlockEntity(pos))
                .filter(java.util.Objects::nonNull).allMatch(be -> RenderFilter.rules().freezes(be))));
        check("scan: the row reads Freeze and its switch is on", Game.get(() -> {
            ResultTree.Node row = find(Scan.tree(), "create:water_wheel");
            return Scan.ruleKind(row).equals(RenderKinds.FROZEN_BLOCK_ENTITY) && !Scan.modeLocked(row);
        }));
        menuScreenshot("8b-scan-page-frozen");
        hiddenPageScreenshot("8c-hidden-page-frozen");
        // The same at the menu's smallest size, where the mode buttons leave names the least room.
        CoreConfig.Window saved = Game.get(CoreConfig::window);
        Game.run(() -> CoreConfig.setWindow(new CoreConfig.Window(10, 10, 500, 250)));
        menuScreenshot("8d-scan-page-frozen-small");
        hiddenPageScreenshot("8e-hidden-page-frozen-small");
        Game.run(() -> CoreConfig.setWindow(saved));
        Game.run(() -> Scan.cycleMode(find(Scan.tree(), "create:water_wheel")));
        Game.ticks(60);
        check("scan: the mode button moves the rule to Hide (" + Game.get(() -> CoreConfig.hiddenEverywhere(RenderKinds.BLOCK_ENTITY)) + ")",
            Game.get(() -> CoreConfig.hiddenEverywhere(RenderKinds.BLOCK_ENTITY).equals(List.of("create:water_wheel"))
                && CoreConfig.hiddenEverywhere(RenderKinds.FROZEN_BLOCK_ENTITY).isEmpty()));
        int loaded = Game.get(() -> (int) allWheels().stream().filter(pos -> !LARGE.contains(pos) && Game.MC.level.getBlockEntity(pos) != null).count());
        check("scan: a type's Everywhere switch hides it in the whole world (" + FlywheelHook.hiddenVisuals() + " of " + loaded + ")",
            FlywheelHook.hiddenVisuals() == loaded);

        setBackend("off");
        Game.ticks(60);
        ScanResult hidden = scan();
        info("Renderer path, hidden everywhere: " + describe(hidden));
        check("scan: with the renderer path, wheels hidden everywhere are listed as hidden", hidden != null && hidden.allHidden() && hidden.count() == near);
        ResultTree.Node hiddenType = Game.get(() -> find(Scan.tree(), "create:water_wheel"));
        Game.run(() -> Scan.setEverywhere(hiddenType, false));
        Game.ticks(40);
        ScanResult timed = scan();
        info("Renderer path: " + describe(timed));
        check("scan: with the renderer path, each wheel's renderer is timed (" + (timed == null ? 0 : timed.weight()) + " ms per frame)",
            timed != null && timed.count() == near && timed.weight() > 0 && timed.hiddenCount() == 0);

        // The row remembers Hide; back to Freeze, then switched on: the renderer path draws the wheels from copies.
        Game.run(() -> Scan.cycleMode(find(Scan.tree(), "create:water_wheel")));
        check("scan: with nothing saved, the mode button just picks the mode", Game.get(() ->
            Scan.ruleKind(find(Scan.tree(), "create:water_wheel")).equals(RenderKinds.FROZEN_BLOCK_ENTITY)
                && CoreConfig.hiddenEverywhere(RenderKinds.FROZEN_BLOCK_ENTITY).isEmpty()));
        Game.run(() -> Scan.setEverywhere(find(Scan.tree(), "create:water_wheel"), true));
        Game.ticks(40);
        long replays = Game.get(() -> RenderFreeze.replays);
        Game.ticks(60);
        long drawn = Game.get(() -> RenderFreeze.replays) - replays;
        ScanResult frozen = scan();
        info("Renderer path, frozen everywhere: copies drawn in 3 s " + drawn + ", " + describe(frozen));
        check("scan: with the renderer path, a saved frozen rule draws the wheels from copies (" + drawn + " in 3 s)", drawn > 0);
        check("scan: frozen wheels are listed as shown, not hidden", frozen != null && frozen.count() == near && frozen.hiddenCount() == 0);
        // A change that isn't one to the frozen types (another filter's rule, a zone's name typed) leaves the copies alone.
        long recordedNew = Game.get(() -> RenderFreeze.recNew);
        Zone named = Game.get(() -> CoreConfig.createZone(0, 0, 0, 1, 1, 1));
        for (String name : List.of("N", "Na", "Nam", "Name")) {
            Game.run(() -> {
                named.name = name;
                CoreConfig.changed();
                CoreConfig.setHiddenEverywhere(OTHER_KIND, "other:" + name.toLowerCase(java.util.Locale.ROOT), true);
            });
            Game.ticks(5);
        }
        long recordedAgain = Game.get(() -> RenderFreeze.recNew) - recordedNew;
        check("scan: naming a zone and other filters' rules keep the frozen copies (" + recordedAgain + " made anew)", recordedAgain == 0);
        Game.run(() -> {
            CoreConfig.deleteZone(named);
            CoreConfig.showEverywhere(OTHER_KIND, e -> true);
        });
        Game.run(() -> Scan.moveEverywhere(RenderKinds.FROZEN_BLOCK_ENTITY, "create:water_wheel", RenderKinds.BLOCK_ENTITY));
        check("scan: the Hidden page's mode button moves an entry", Game.get(() ->
            CoreConfig.hiddenEverywhere(RenderKinds.BLOCK_ENTITY).equals(List.of("create:water_wheel"))
                && CoreConfig.hiddenEverywhere(RenderKinds.FROZEN_BLOCK_ENTITY).isEmpty()));
        Game.run(() -> Scan.setEverywhere(find(Scan.tree(), "create:water_wheel"), false));
        check("scan: switching it off deletes the rule", Game.get(() -> CoreConfig.hiddenEverywhere(RenderKinds.BLOCK_ENTITY).isEmpty()));
        setBackend("DEFAULT");
        Game.run(() -> {
            for (Zone zone : CoreConfig.zones()) CoreConfig.deleteZone(zone);
            Scan.reset();
            ScanSettings.setScanSeconds(ScanSettings.SECONDS.defaultValue());
            ScanSettings.setScanRadius(ScanSettings.RADIUS.defaultValue());
        });
    }

    private static String describe(ScanResult r) {
        return r == null ? "none" : String.format(Locale.ROOT, "%d (%d hidden), %.3f ms per frame, %d blocks", r.count(), r.hiddenCount(), r.weight(), r.spawnBlocks().size());
    }

    /** The menu open on the Scan page, and its guide, for a look at the render rows and their section. */
    private static void menuScreenshot(String name) {
        Game.run(() -> {
            Game.MC.options.hideGui = false;
            Game.MC.setScreen(new FilterMenuScreen(null, ScanPage.ID));
        });
        Game.ticks(10);
        Game.screenshot(name);
        Game.run(() -> Game.MC.setScreen(new GuideScreen(Game.MC.screen)));
        Game.ticks(10);
        Game.screenshot(name + "-guide");
        Game.run(() -> {
            Game.MC.setScreen(null);
            Game.MC.options.hideGui = true;
        });
    }

    /** The menu open on the Hidden page. */
    private static void hiddenPageScreenshot(String name) {
        Game.run(() -> {
            Game.MC.options.hideGui = false;
            Game.MC.setScreen(new FilterMenuScreen(null, HiddenPage.ID));
        });
        Game.ticks(10);
        Game.screenshot(name);
        Game.run(() -> {
            Game.MC.setScreen(null);
            Game.MC.options.hideGui = true;
        });
    }

    /** How far the scan checks record, in blocks. */
    private static final int SCAN_RADIUS = 8;

    /** Runs a scan at the crosshair and returns what it saw of the water wheel type, or null. */
    private static ScanResult scan() {
        Game.run(Scan::start);
        Game.waitFor("the scan to end", 20, () -> !Game.get(Scan::isRunning));
        return Game.get(() -> Scan.result(RenderKinds.BLOCK_ENTITY, "create:water_wheel"));
    }

    /** Water wheels (not large ones) whose block entity is loaded within the scan's radius of its center. */
    private static int wheelsNearScan() {
        var center = Scan.target().getCenter();
        return (int) allWheels().stream().filter(pos -> !LARGE.contains(pos) && Game.MC.level.getBlockEntity(pos) != null
            && pos.getCenter().distanceTo(center) <= SCAN_RADIUS).count();
    }

    /** The row for [key] anywhere in [nodes]. */
    private static ResultTree.Node find(List<ResultTree.Node> nodes, String key) {
        for (ResultTree.Node node : nodes) {
            if (node.role == ResultTree.Role.LEAF && node.name.equals(key)) return node;
            ResultTree.Node inside = find(node.children, key);
            if (inside != null) return inside;
        }
        return null;
    }

    /**
     * In a big modpack the first client tick can come before Create has registered its visualizers (seen in ATM10:
     * Render Filter never wrapped them, so nothing hid). Wheels drawn with Create's own visualizer must still hide
     * once a zone is set.
     */
    private static void lateWrap() {
        RenderFilter.clearZones();
        RenderFilter.setEnabled(true);
        Game.run(() -> FlywheelHook.unwrapAll());
        Game.run(() -> Game.MC.levelRenderer.allChanged()); // every visual made again, unwrapped
        Game.ticks(100);
        RenderFilter.addZone(DEMO_A, DEMO_B);
        Game.ticks(60);
        int inside = Game.get(() -> countLoaded(true));
        int empty = FlywheelHook.hiddenVisuals();
        check("wheels drawn before Render Filter could wrap Create's visualizer hide once a zone is set (" + empty + " of " + inside + ")", empty == inside);
        Game.screenshot("6-late-wrap-filter-on");
    }

    /** With a shader pack only the renderer path exists: hide, keep function, show again. */
    private static void shaderChecks() {
        RenderFilter.clearZones();
        RenderFilter.addZone(DEMO_A, DEMO_B);
        RenderFilter.setEnabled(false);
        Game.ticks(100);
        float inSpeed = serverSpeed(SPIN_IN), outSpeed = serverSpeed(SPIN_OUT), inCapacity = serverCapacity(SPIN_IN);
        check("the water-driven wheels turn (setup)", inSpeed != 0 && outSpeed != 0);
        Game.screenshot("1-shaders-filter-off");
        RenderFilter.setEnabled(true);
        Game.ticks(20);
        long before = RenderFilter.rendererSkips;
        Game.ticks(20);
        long skips = RenderFilter.rendererSkips - before;
        info("Shaders, filter on: renderer draws skipped over 20 ticks: " + skips);
        check("shaders: wheels in the zone are skipped", skips > 0);
        Game.screenshot("2-shaders-filter-on");
        functionUnchanged(inSpeed, outSpeed, inCapacity);
        RenderFilter.setEnabled(false);
        Game.ticks(20);
        before = RenderFilter.rendererSkips;
        Game.ticks(20);
        check("shaders: switching off draws every wheel again", RenderFilter.rendererSkips == before);
    }

    /**
     * Shaders switched off and on while wheels are frozen, with a frozen chest beside one (the owner's report,
     * 2026-12-21): off, Flywheel draws the wheels moving, so their still copies must go at once, though the chest keeps
     * their chunk section's copies drawn; on again, the wheels must come back from new copies.
     */
    private static void shaderSwitchChecks() {
        BlockPos chest = SPIN_IN.above(3);
        Game.server(level -> level.setBlock(chest, Blocks.CHEST.defaultBlockState(), 3));
        BlockEntityType<?> wheel = BuiltInRegistries.BLOCK_ENTITY_TYPE.get(ResourceLocation.parse("create:water_wheel"));
        RenderFilter.clearZones();
        RenderFilter.addZone(DEMO_A, DEMO_B);
        RenderFilter.setTypes(List.of(), List.of(), List.of("create:water_wheel", "minecraft:chest"));
        RenderFilter.setEnabled(true);
        Game.ticks(100);
        check("shaders: frozen wheels are drawn from copies (setup)", copiesDrawnIn(40) > 0 && copies(wheel) > 0);
        Game.screenshot("3-shaders-frozen");
        for (int round = 1; round <= 2; round++) {
            setShaders(false);
            check("shaders off: Flywheel draws (setup)", Game.get(BackendManager::isBackendOn));
            int soon = copies(wheel);
            Game.screenshot("4-shaders-off-frozen-" + round);
            check("shaders off (" + round + "): the frozen chest is still drawn from its copy (setup)",
                copiesDrawnIn(40) > 0 && copies(BlockEntityType.CHEST) == 1);
            check("shaders off (" + round + "): no frozen copy of a wheel stays beside the moving ones (" + soon + " did)", soon == 0);
            setShaders(true);
            check("shaders on again (" + round + "): the frozen wheels are drawn from copies", copiesDrawnIn(40) > 0 && copies(wheel) > 0);
            Game.screenshot("5-shaders-on-frozen-" + round);
        }
        Game.server(level -> level.setBlock(chest, Blocks.AIR.defaultBlockState(), 3));
        RenderFilter.setTypes(RenderFilter.DEFAULT_TYPES, List.of(), List.of());
    }

    private static int copies(BlockEntityType<?> type) {
        return Game.get(() -> RenderFreeze.copiesOf(type));
    }

    /** How many merged copies are drawn in the next [ticks] ticks. */
    private static long copiesDrawnIn(int ticks) {
        long before = Game.get(() -> RenderFreeze.sectionDraws);
        Game.ticks(ticks);
        return Game.get(() -> RenderFreeze.sectionDraws) - before;
    }

    /** Switches the shader pack on or off as Iris's own key and screen do. */
    private static void setShaders(boolean on) {
        Game.run(() -> {
            try {
                Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                Object config = api.getMethod("getConfig").invoke(api.getMethod("getInstance").invoke(null));
                Class.forName("net.irisshaders.iris.api.v0.IrisApiConfig").getMethod("setShadersEnabledAndApply", boolean.class).invoke(config, on);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        });
        Game.ticks(60); // meshes and visuals rebuilt; well within the time unused copies are kept
    }

    /** The active Iris shader pack, read by reflection so the bench still compiles without Iris. */
    private static String shaderPack() {
        try {
            Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Object instance = api.getMethod("getInstance").invoke(null);
            return "Iris shaders in use: " + api.getMethod("isShaderPackInUse").invoke(instance);
        } catch (ReflectiveOperationException e) {
            return "Iris not found (" + e + ")";
        }
    }

    private static void functionUnchanged(float inSpeed, float outSpeed, float inCapacity) {
        Game.ticks(40);
        String b = " [" + backend() + "]";
        check("server: hidden spinner still turns at the same speed" + b, serverSpeed(SPIN_IN) == inSpeed);
        check("server: hidden spinner still adds the same stress capacity" + b, serverCapacity(SPIN_IN) == inCapacity);
        check("server: spinner outside unchanged" + b, serverSpeed(SPIN_OUT) == outSpeed);
        check("client: hidden spinner's block entity is loaded, not removed, and turns at the server's speed" + b, Game.get(() -> {
            BlockEntity be = Game.MC.level.getBlockEntity(SPIN_IN);
            return be instanceof KineticBlockEntity k && !be.isRemoved() && k.getSpeed() == inSpeed;
        }));
    }

    private static int countLoaded(boolean inZone) {
        int n = 0;
        for (BlockPos pos : allWheels()) {
            BlockEntity be = Game.MC.level.getBlockEntity(pos);
            if (be != null && RenderFilter.rules().inZone(pos) == inZone) n++;
        }
        return n;
    }

    private static int countHidden(boolean inZone) {
        int n = 0;
        for (BlockPos pos : allWheels()) {
            BlockEntity be = Game.MC.level.getBlockEntity(pos);
            if (be != null && RenderFilter.rules().inZone(pos) == inZone && RenderFilter.rules().hides(be)) n++;
        }
        return n;
    }

    private static List<BlockPos> allWheels() {
        List<BlockPos> all = new ArrayList<>();
        for (int i = 0; i < SIDE; i++) {
            for (int j = 0; j < SIDE; j++) all.add(GRID_MIN.offset(i * SPACING, 0, j * SPACING));
        }
        all.add(SPIN_IN);
        all.add(SPIN_OUT);
        all.addAll(LARGE);
        return all;
    }

    private static float serverSpeed(BlockPos pos) {
        return Game.serverGet(level -> level.getBlockEntity(pos) instanceof KineticBlockEntity k ? k.getSpeed() : Float.NaN);
    }

    private static float serverCapacity(BlockPos pos) {
        return Game.serverGet(level -> level.getBlockEntity(pos) instanceof KineticBlockEntity k ? k.calculateAddedStressCapacity() : Float.NaN);
    }

    // ------------------------------------------------------------------ Frame times

    private static void perf() {
        int blocks = Integer.getInteger("rfbench.blocks", 6);
        int seconds = Integer.getInteger("rfbench.blockSeconds", 8);
        RenderFilter.clearZones();
        RenderFilter.addZone(new BlockPos(-20, Y - 8, -20), new BlockPos(GRID_MAX.getX() + 8, Y + 8, GRID_MAX.getZ() + 8));
        info("");
        info("Frame times: zone around every wheel; " + blocks + " blocks of " + seconds + " s per backend, order off,on,on,off,...");
        // With a shader pack on, Flywheel can't draw at all, so there is one condition and nothing to switch.
        String[] backends = SHADERS ? new String[] {"shaders"} : new String[] {"indirect", "instancing", "off"};
        for (String backend : backends) {
            if (!SHADERS) setBackend(backend);
            RenderFilter.setEnabled(false);
            Game.sleep(5000); // warm up
            List<FrameStats.Result> off = new ArrayList<>(), on = new ArrayList<>();
            for (int i = 0; i < blocks; i++) {
                boolean filter = (i % 4 == 1 || i % 4 == 2); // ABBA, so slow drift cancels out
                RenderFilter.setEnabled(filter);
                Game.sleep(2000);
                FrameStats.Result r = measure(seconds);
                (filter ? on : off).add(r);
                info(String.format(Locale.ROOT, "  %-10s %-3s %s", backend, filter ? "on" : "off", r.line()));
            }
            summary(backend, off, on);
        }
        // What the same view costs with no wheels at all: the most hiding could ever give back.
        RenderFilter.setEnabled(false);
        Game.server(level -> {
            for (BlockPos pos : allWheels()) level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        });
        Game.ticks(60);
        for (String backend : backends) {
            if (!SHADERS) setBackend(backend);
            Game.sleep(4000);
            info(String.format(Locale.ROOT, "  %-10s no wheels at all: %s", backend, measure(seconds).line()));
        }
        if (!SHADERS) setBackend("DEFAULT");
    }

    private static FrameStats.Result measure(int seconds) {
        Game.run(() -> FrameStats.start(seconds * 4000));
        Game.sleep(seconds * 1000L);
        return Game.get(FrameStats::stop);
    }

    private static void summary(String backend, List<FrameStats.Result> off, List<FrameStats.Result> on) {
        double offFps = mean(off, FrameStats.Result::avgFps), onFps = mean(on, FrameStats.Result::avgFps);
        double offMs = mean(off, FrameStats.Result::meanMs), onMs = mean(on, FrameStats.Result::meanMs);
        double offLow = mean(off, FrameStats.Result::onePercentLowFps), onLow = mean(on, FrameStats.Result::onePercentLowFps);
        info(String.format(Locale.ROOT, "%-10s filter off %.1f FPS (%.2f ms, 1%% low %.1f) -> on %.1f FPS (%.2f ms, 1%% low %.1f): %+.1f%% FPS, %+.2f ms/frame; block FPS off %s on %s",
            backend, offFps, offMs, offLow, onFps, onMs, onLow, 100 * (onFps / offFps - 1), onMs - offMs, fpsList(off), fpsList(on)));
    }

    private static double mean(List<FrameStats.Result> rs, java.util.function.ToDoubleFunction<FrameStats.Result> f) {
        return rs.stream().mapToDouble(f).average().orElse(Double.NaN);
    }

    private static String fpsList(List<FrameStats.Result> rs) {
        return rs.stream().map(r -> String.format(Locale.ROOT, "%.0f", r.avgFps())).toList().toString();
    }

    // ------------------------------------------------------------------ Flywheel backend

    /** Switches with Flywheel's own client command (`/flywheel backend <id>`), which also rebuilds the world's meshes. */
    static void setBackend(String id) {
        Game.run(() -> Game.MC.player.connection.sendCommand("flywheel backend " + id));
        Game.ticks(5);
        boolean wantOn = !id.equals("off");
        Game.waitFor("Flywheel backend " + id, 30, () -> BackendManager.isBackendOn() == wantOn);
        Game.ticks(100); // meshes and visuals rebuilt
        info("Flywheel backend now: " + backend());
    }

    static String backend() {
        return Game.get(() -> String.valueOf(Backend.REGISTRY.getId(BackendManager.currentBackend())));
    }

    // ------------------------------------------------------------------ Output

    static void check(String what, boolean ok) {
        if (!ok) failed++;
        info((ok ? "PASS    " : "FAIL    ") + what);
        if (!ok) Game.screenshot("failed-" + what.replaceAll("[^A-Za-z0-9]+", "-"));
    }

    static void info(String line) {
        LOGGER.info(line);
        synchronized (OUT) {
            OUT.add(line);
        }
    }

    private static void finish(int exitCode) {
        String text;
        synchronized (OUT) {
            text = String.join("\n", OUT) + "\n" + (failed == 0 ? "All checks passed" : failed + " checks failed") + "\n";
        }
        LOGGER.info("Results:\n{}", text);
        try {
            Files.writeString(Path.of("results.txt"), text);
        } catch (java.io.IOException e) {
            LOGGER.error("Couldn't write results.txt", e);
        }
        Runtime.getRuntime().halt(exitCode);
    }
}
