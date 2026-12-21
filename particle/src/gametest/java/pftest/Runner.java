package pftest;

import filtercore.config.FilterMode;
import filtercore.config.CoreConfig;
import filtercore.config.Zone;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import particlefilter.filter.ParticlePattern;
import filtercore.scan.Scan;
import filtercore.scan.ScanSettings;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Plays every test once in a fresh world, writes what happened to results.txt in the run folder and quits the game:
 * exit code 0 if all passed, 1 if any failed, 2 if the run itself broke or took too long. {@code -Ponly=<text>} on
 * Gradle's command line runs only the tests whose name contains the text.
 */
final class Runner {

    private static final Logger LOGGER = LoggerFactory.getLogger("pftest");
    /** A whole run takes a minute or two; past this, something hangs. */
    private static final long LIMIT_MS = 10 * 60 * 1000;

    private static final Map<String, Runnable> TESTS = new LinkedHashMap<>();

    private Runner() {}

    static void test(String name, Runnable body) {
        if (TESTS.put(name, body) != null) throw new IllegalArgumentException("Two tests are named " + name);
    }

    static void start() {
        daemon("pftest", Runner::playAll);
        daemon("pftest watchdog", () -> {
            try {
                Thread.sleep(LIMIT_MS);
            } catch (InterruptedException e) {
                return;
            }
            Thread.getAllStackTraces().forEach((thread, stack) -> {
                if (thread.getName().equals("Render thread") || thread.getName().equals("pftest")) LOGGER.error("{}: {}", thread.getName(), List.of(stack));
            });
            finish(List.of("BROKEN  the run took longer than " + LIMIT_MS / 60_000 + " minutes"), 2);
        });
    }

    private static void daemon(String name, Runnable body) {
        Thread thread = new Thread(body, name);
        thread.setDaemon(true);
        thread.start();
    }

    private static void playAll() {
        List<String> lines = new ArrayList<>();
        int failed = 0;
        try {
            BasicTests.register();
            HereTests.register();
            MenuTests.register();
            Game.waitForTitleScreen();
            BasicTests.beforeJoining();
            Game.openTestWorld();
            String only = System.getProperty("pftest.only", "");
            for (Map.Entry<String, Runnable> test : TESTS.entrySet()) {
                if (!test.getKey().contains(only)) continue;
                try {
                    if (!test.getKey().equals(BasicTests.MOVED_ZONES)) reset();
                    test.getValue().run();
                    lines.add("PASS    " + test.getKey());
                } catch (Throwable t) {
                    failed++;
                    lines.add("FAIL    " + test.getKey() + "\n        " + t);
                    LOGGER.error("Failed: {}", test.getKey(), t);
                    Game.screenshot("failed-" + test.getKey().replaceAll("[^A-Za-z0-9]+", "-"));
                }
            }
            if (lines.isEmpty()) throw new IllegalStateException("No test's name contains \"" + only + "\"");
        } catch (Throwable t) {
            LOGGER.error("The test run broke", t);
            lines.add("BROKEN  " + t);
            finish(lines, 2);
        }
        lines.add(0, (lines.size() - failed) + " of " + lines.size() + " passed");
        finish(lines, failed == 0 ? 0 : 1);
    }

    /** Puts the mod back to a fresh install with no scan, rules or zones, and the player on the first test spot. */
    private static void reset() {
        Menu.close();
        Game.run(() -> {
            Scan.reset();
            CoreConfig.batch(() -> {
                for (Zone zone : List.copyOf(CoreConfig.zones())) CoreConfig.deleteZone(zone);
                CoreConfig.showEverywhere(ParticlePattern.KIND, entry -> true);
                CoreConfig.setMode(FilterMode.ALL);
                ScanSettings.setScanSeconds(1);
                ScanSettings.setScanRadius(ScanSettings.RADIUS.max());
                ScanSettings.setSourceDistance(ScanSettings.SOURCE_DISTANCE.defaultValue());
                ScanSettings.setMaxZones(ScanSettings.MAX_ZONES.defaultValue());
                ScanSettings.setMergePercent(ScanSettings.MERGE_PERCENT.defaultValue());
                ScanSettings.setZoneOptionsOpen(false);
                CoreConfig.setWindow(null);
                CoreConfig.setWalkInMenu(false);
            });
        });
        Game.standOn(Spots.FIRST);
    }

    private static void finish(List<String> lines, int exitCode) {
        String text = String.join("\n", lines) + "\n";
        LOGGER.info("Results:\n{}", text);
        try {
            Files.writeString(Path.of("results.txt"), text);
        } catch (java.io.IOException e) {
            LOGGER.error("Couldn't write results.txt", e);
        }
        // The world is thrown away, so there is nothing to save.
        Runtime.getRuntime().halt(exitCode);
    }
}
