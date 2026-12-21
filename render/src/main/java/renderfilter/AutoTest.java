package renderfilter;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import java.io.Serial;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * {@code /renderfilter test}: measures, where the player stands, what hiding would save, with nothing to read or type
 * in between. It profiles the view, then compares frame times with nothing hidden against hiding everything nearby, and
 * against hiding each of the most expensive types alone (alternating blocks: off, on, on, off), and writes a plain
 * report to {@code renderfilter/test-<time>.txt}. The player's own rules, FPS limit and vsync are put back afterwards.
 * Runs on its own thread and touches the game only through {@link #onClient}.
 */
public final class AutoTest {

    /** How big the zone around the player is, how many types to try alone, and the block sizes. */
    public record Options(int radius, int topTypes, int blocks, int blockSeconds, int settleSeconds, int profileSeconds) {
        public static final Options DEFAULT = new Options(64, 5, 4, 5, 2, 10);
    }

    /** One comparison: mean frame time with nothing hidden, and with [what] hidden. */
    public record Comparison(String what, double offMs, double onMs, List<Double> offBlocks, List<Double> onBlocks, double predictedMs) {
        public double savedMs() {
            return offMs - onMs;
        }

        /** Half the largest spread between blocks of the same condition: how far a saving can be off by noise alone. */
        public double noiseMs() {
            return Math.max(spread(offBlocks), spread(onBlocks)) / 2;
        }

        static double spread(List<Double> xs) {
            return xs.stream().mapToDouble(d -> d).max().orElse(0) - xs.stream().mapToDouble(d -> d).min().orElse(0);
        }
    }

    public record Result(Path file, String summary, RenderProfiler.Report profile, List<Comparison> comparisons) {}

    /**
     * A flight test ({@link #fly}): an orbit of [radius] blocks [height] above the start at [speed] blocks/s, and a
     * line [lineLength] blocks out and back at [lineSpeed]; [blocks] laps per comparison (alternating off, on, on,
     * off), each after [settleSeconds] of flying with the new rules.
     */
    public record FlyOptions(double radius, double height, double speed, double lineLength, double lineSpeed, int blocks, int settleSeconds) {
        public static final FlyOptions DEFAULT = new FlyOptions(32, 12, 11, 160, 22, 4, 4);
    }

    /** One measured lap: with the rules on or off, its frame times, and what freezing did during it (and how many sections it merged). */
    public record FlyLap(boolean on, FrameStats.Result frames, String freezing, long merges) {}

    /** Laps of one path with nothing listed against [what] (frozen or hidden). */
    public record FlyComparison(String path, String what, List<FlyLap> laps) {
        public double offMs() {
            return mean(laps.stream().filter(l -> !l.on()).map(l -> l.frames().meanMs()).toList());
        }

        public double onMs() {
            return mean(laps.stream().filter(FlyLap::on).map(l -> l.frames().meanMs()).toList());
        }

        public double offP99() {
            return mean(laps.stream().filter(l -> !l.on()).map(l -> l.frames().p99Ms()).toList());
        }

        public double onP99() {
            return mean(laps.stream().filter(FlyLap::on).map(l -> l.frames().p99Ms()).toList());
        }

        /** Half the largest spread between laps of the same condition. */
        public double noiseMs() {
            return Math.max(Comparison.spread(laps.stream().filter(l -> !l.on()).map(l -> l.frames().meanMs()).toList()),
                Comparison.spread(laps.stream().filter(FlyLap::on).map(l -> l.frames().meanMs()).toList())) / 2;
        }
    }

    public record FlyResult(Path file, String summary, List<FlyComparison> comparisons) {}

    private static volatile boolean running;

    private AutoTest() {}

    public static boolean running() {
        return running;
    }

    /** Starts the test; [done] gets the result (on the test's thread), or null if it stopped early. */
    public static boolean start(Options options, String label, Consumer<Result> done) {
        if (running) return false;
        running = true;
        Thread thread = new Thread(() -> {
            Result result = null;
            try {
                result = run(options, label);
            } catch (Stopped e) {
                tell("Render Filter test stopped: " + e.getMessage());
            } catch (Throwable t) {
                RenderFilter.LOGGER.error("The render test broke", t);
                tell("Render Filter test broke: " + t);
            } finally {
                running = false;
                if (done != null) done.accept(result);
            }
        }, "Render Filter test");
        thread.setDaemon(true);
        thread.start();
        return true;
    }

    /**
     * {@code /renderfilter test fly}: flies the camera ({@link Flight}) around [center] and out towards [yaw] and back,
     * and compares frame times with nothing listed against every block entity frozen, and against everything hidden,
     * in a zone around the whole flight. Writes {@code renderfilter/fly-<time>.txt}; [done] gets the result, or null.
     */
    public static boolean fly(FlyOptions options, Vec3 center, float yaw, String label, Consumer<FlyResult> done) {
        if (running) return false;
        running = true;
        Thread thread = new Thread(() -> {
            FlyResult result = null;
            try {
                result = flyNow(options, center, yaw, label);
                tell("Render Filter flight test done. " + result.summary() + " Report: " + result.file().getFileName());
            } catch (Stopped e) {
                tell("Render Filter flight test stopped: " + e.getMessage());
            } catch (Throwable t) {
                RenderFilter.LOGGER.error("The flight test broke", t);
                tell("Render Filter flight test broke: " + t);
            } finally {
                running = false;
                if (done != null) done.accept(result);
            }
        }, "Render Filter flight test");
        thread.setDaemon(true);
        thread.start();
        return true;
    }

    /** The same on the calling thread (not the game's), for the bench. */
    public static FlyResult flyNow(FlyOptions o, Vec3 center, float yaw, String label) throws Exception {
        Minecraft mc = Minecraft.getInstance();
        RenderFilter.Snapshot saved = onClient(RenderFilter::snapshot);
        int savedLimit = onClient(() -> mc.options.framerateLimit().get());
        boolean savedVsync = onClient(() -> mc.options.enableVsync().get());
        String startedAt = LocalDateTime.now().toString();
        List<Flight.Path> paths = List.of(Flight.orbit(center, o.radius(), o.height(), o.speed()),
            Flight.outAndBack(center, yaw, o.lineLength(), o.height(), o.lineSpeed()));
        List<FlyComparison> results = new ArrayList<>();
        try {
            onClient(() -> {
                mc.getWindow().setFramerateLimit(260);
                mc.getWindow().updateVsync(false);
                BlockPos at = BlockPos.containing(center);
                int reach = (int) Math.ceil(Math.max(o.radius(), o.lineLength()) + 64);
                RenderFilter.clearZonesQuietly();
                RenderFilter.addZone(at.offset(-reach, -128, -reach), at.offset(reach, 128, reach));
                RenderFilter.setTypes(List.of(), List.of());
                RenderFilter.setEnabled(true);
                return null;
            });
            for (Flight.Path path : paths) {
                onClient(() -> {
                    Flight.start(path);
                    return null;
                });
                flySleep(o.settleSeconds() * 1000L);
                results.add(flyCompare(path, "frozen: every block entity", List.of(), List.of(), List.of("*"), o));
                results.add(flyCompare(path, "hidden: everything with a renderer", List.of("*"), List.of("*"), List.of(), o));
            }
        } finally {
            onClient(() -> {
                Flight.stop();
                RenderFilter.restore(saved);
                mc.getWindow().setFramerateLimit(savedLimit);
                mc.getWindow().updateVsync(savedVsync);
                return null;
            });
        }
        return flyReport(o, label, startedAt, center, paths, results);
    }

    private static FlyComparison flyCompare(Flight.Path path, String what, List<String> blocks, List<String> entities, List<String> frozen,
                                            FlyOptions o) {
        List<FlyLap> laps = new ArrayList<>();
        for (int i = 0; i < o.blocks(); i++) {
            boolean on = i % 4 == 1 || i % 4 == 2;
            onClient(() -> {
                RenderFilter.setTypes(on ? blocks : List.of(), on ? entities : List.of(), on ? frozen : List.of());
                return null;
            });
            flySleep(o.settleSeconds() * 1000L);
            long[] before = freezeCounters();
            onClient(() -> {
                FrameStats.start((int) (path.seconds() * 8000)); // room for 8000 FPS
                return null;
            });
            flySleep((long) (path.seconds() * 1000));
            FrameStats.Result r = onClient(FrameStats::stop);
            long[] after = freezeCounters();
            String freezing = String.format(Locale.ROOT, "recorded %d (new %d, distance %d, state %d, data %d; %d came out the same), relit %d, "
                    + "sections merged %d, left to the renderer %d; put off: recordings %d, merges %d",
                after[0] - before[0], after[1] - before[1], after[2] - before[2], after[3] - before[3], after[4] - before[4], after[8] - before[8],
                after[5] - before[5], after[6] - before[6], after[7] - before[7], after[9] - before[9], after[10] - before[10]);
            laps.add(new FlyLap(on, r, freezing, after[6] - before[6]));
            RenderFilter.LOGGER.info("Flight test, {}, {} {}: {}; {}", path.describe(), what, on ? "on" : "off", r.line(), freezing);
        }
        onClient(() -> {
            RenderFilter.setTypes(List.of(), List.of());
            return null;
        });
        return new FlyComparison(path.describe(), what, laps);
    }

    private static long[] freezeCounters() {
        return onClient(() -> new long[]{RenderFreeze.records, RenderFreeze.recNew, RenderFreeze.recBand, RenderFreeze.recState,
            RenderFreeze.recData, RenderFreeze.recLight, RenderFreeze.merges, RenderFreeze.passed, RenderFreeze.recSame, RenderFreeze.recDeferred,
            RenderFreeze.mergesDeferred});
    }

    private static FlyResult flyReport(FlyOptions o, String label, String startedAt, Vec3 center, List<Flight.Path> paths,
                                       List<FlyComparison> results) throws Exception {
        List<String> summary = new ArrayList<>();
        for (Flight.Path path : paths) {
            List<FlyComparison> of = results.stream().filter(c -> c.path().equals(path.describe())).toList();
            summary.add(String.format(Locale.ROOT, "%s: nothing %.2f ms, frozen %.2f ms, hidden %.2f ms per frame",
                path.describe().split(",")[0], of.get(0).offMs(), of.get(0).onMs(), of.get(1).onMs()));
        }
        String line = "Flying: " + String.join("; ", summary) + ".";
        List<String> lines = new ArrayList<>();
        lines.add("Render Filter flight test" + (label.isEmpty() ? "" : " (" + label + ")") + ", started " + startedAt);
        lines.add("");
        lines.add(line);
        lines.add("");
        lines.add("Mean frame time while flying (ms; lower is better; \"change\" = on minus off, negative = faster):");
        lines.add(String.format(Locale.ROOT, "  %-44s %-36s %8s %8s %8s %8s %8s %8s", "path", "on", "off ms", "on ms", "change", "noise +-", "off p99", "on p99"));
        for (FlyComparison c : results) {
            lines.add(String.format(Locale.ROOT, "  %-44s %-36s %8.2f %8.2f %+8.2f %8.2f %8.2f %8.2f", c.path(), c.what(), c.offMs(), c.onMs(),
                c.onMs() - c.offMs(), c.noiseMs(), c.offP99(), c.onP99()));
        }
        lines.add("");
        lines.add("Each lap:");
        for (FlyComparison c : results) {
            for (FlyLap lap : c.laps()) {
                lines.add("  " + c.path() + " | " + c.what() + " " + (lap.on() ? "on" : "off") + ": " + lap.frames().line()
                    + (lap.on() && c.what().startsWith("frozen") ? "; " + lap.freezing() : ""));
            }
        }
        lines.add("");
        lines.add(String.format(Locale.ROOT, "Center %.1f %.1f %.1f; %d laps per comparison, %d s of flying after each switch before a lap is measured.",
            center.x, center.y, center.z, o.blocks(), o.settleSeconds()));
        Path dir = Minecraft.getInstance().gameDirectory.toPath().resolve("renderfilter");
        Files.createDirectories(dir);
        Path file = dir.resolve("fly-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".txt");
        Files.write(file, lines);
        return new FlyResult(file, line, results);
    }

    /** Waits while flying, stopping if the player left the world. */
    private static void flySleep(long millis) {
        long until = System.currentTimeMillis() + millis;
        while (System.currentTimeMillis() < until) {
            try {
                Thread.sleep(Math.min(250, Math.max(1, until - System.currentTimeMillis())));
            } catch (InterruptedException e) {
                throw new Stopped("interrupted");
            }
            if (onClient(() -> Minecraft.getInstance().level == null)) throw new Stopped("left the world");
        }
    }

    private static final class Stopped extends RuntimeException {
        @Serial
        private static final long serialVersionUID = 1L;

        Stopped(String why) {
            super(why);
        }
    }

    private static Result run(Options o, String label) throws Exception {
        Minecraft mc = Minecraft.getInstance();
        RenderFilter.Snapshot saved = onClient(RenderFilter::snapshot);
        int savedLimit = onClient(() -> mc.options.framerateLimit().get());
        boolean savedVsync = onClient(() -> mc.options.enableVsync().get());
        Vec3 start = onClient(() -> mc.gameRenderer.getMainCamera().getPosition());
        String startedAt = LocalDateTime.now().toString();
        try {
            onClient(() -> {
                // Frame times must not be capped, or every saving disappears into the cap.
                mc.getWindow().setFramerateLimit(260);
                mc.getWindow().updateVsync(false);
                BlockPos at = BlockPos.containing(start);
                RenderFilter.clearZonesQuietly();
                RenderFilter.addZone(at.offset(-o.radius(), -o.radius(), -o.radius()), at.offset(o.radius(), o.radius(), o.radius()));
                RenderFilter.setTypes(List.of(), List.of());
                RenderFilter.setEnabled(true);
                return null;
            });
            int comparisons = 2 + 2 * o.topTypes();
            int seconds = 5 + o.profileSeconds() + comparisons * o.blocks() * (o.blockSeconds() + o.settleSeconds());
            tell(String.format(Locale.ROOT, "Render Filter test: hold still and don't touch anything for about %d minutes.", Math.round(seconds / 60.0)));
            sleep(5000, start);

            CompletableFuture<RenderProfiler.Report> profiled = new CompletableFuture<>();
            onClient(() -> {
                RenderFilter.profile(o.profileSeconds(), profiled::complete);
                return null;
            });
            RenderProfiler.Report profile = profiled.get(o.profileSeconds() + 60L, TimeUnit.SECONDS);
            checkStill(start);

            List<Comparison> results = new ArrayList<>();
            results.add(compare("everything with a renderer nearby (all types)", List.of("*"), List.of("*"), List.of(), profile.totalRendererMs(), o, start));
            // Freezing (prototype): every block entity drawn from a recording; entities can't be frozen.
            results.add(compare("frozen: every block entity nearby", List.of(), List.of(), List.of("*"), profile.totalRendererMs(), o, start));
            int picked = 0;
            for (RenderProfiler.Row row : profile.rows()) {
                if (picked >= o.topTypes()) break;
                if (row.totalMs() < 0.01 || row.id().equals("minecraft:player")) continue;
                boolean entity = row.kind().equals("entity");
                results.add(compare(row.id(), entity ? List.of() : List.of(row.id()), entity ? List.of(row.id()) : List.of(), List.of(), row.totalMs(), o, start));
                if (!entity) results.add(compare("frozen: " + row.id(), List.of(), List.of(), List.of(row.id()), row.totalMs(), o, start));
                picked++;
            }
            Result result = report(o, label, startedAt, start, profile, results);
            tell("Render Filter test done. " + result.summary() + " Report: " + result.file().getFileName());
            return result;
        } finally {
            onClient(() -> {
                RenderFilter.restore(saved);
                mc.getWindow().setFramerateLimit(savedLimit);
                mc.getWindow().updateVsync(savedVsync);
                return null;
            });
        }
    }

    /** Alternating blocks (off, on, on, off, ...) of nothing hidden against [blocks]/[entities] hidden and [frozen] frozen. */
    private static Comparison compare(String what, List<String> blocks, List<String> entities, List<String> frozen, double predicted,
                                      Options o, Vec3 start) {
        List<Double> off = new ArrayList<>(), on = new ArrayList<>();
        for (int i = 0; i < o.blocks(); i++) {
            boolean hide = i % 4 == 1 || i % 4 == 2;
            onClient(() -> {
                RenderFilter.setTypes(hide ? blocks : List.of(), hide ? entities : List.of(), hide ? frozen : List.of());
                return null;
            });
            sleep(o.settleSeconds() * 1000L, start);
            onClient(() -> {
                FrameStats.start(o.blockSeconds() * 4000);
                return null;
            });
            sleep(o.blockSeconds() * 1000L, start);
            FrameStats.Result r = onClient(FrameStats::stop);
            (hide ? on : off).add(r.meanMs());
            RenderFilter.LOGGER.info("Test {} {}: {}", what, hide ? "hidden" : "shown", r.line());
        }
        onClient(() -> {
            RenderFilter.setTypes(List.of(), List.of());
            return null;
        });
        return new Comparison(what, mean(off), mean(on), off, on, predicted);
    }

    private static Result report(Options o, String label, String startedAt, Vec3 at, RenderProfiler.Report profile, List<Comparison> results) throws Exception {
        Comparison all = results.get(0), frozen = results.get(1);
        String summary = String.format(Locale.ROOT, "Now %.0f FPS (%.2f ms per frame). Hiding everything with a renderer nearby: %.0f FPS (%.2f ms). "
                + "Freezing every block entity nearby: %.0f FPS (%.2f ms).",
            1000 / all.offMs(), all.offMs(), 1000 / all.onMs(), all.onMs(), 1000 / frozen.onMs(), frozen.onMs());
        List<String> lines = new ArrayList<>();
        lines.add("Render Filter test" + (label.isEmpty() ? "" : " (" + label + ")") + ", started " + startedAt);
        lines.add("");
        lines.add(summary);
        lines.add("");
        lines.add("What hiding or freezing (\"frozen:\" rows) saves here (milliseconds per frame; more saved = more FPS):");
        lines.add(String.format(Locale.ROOT, "  %-48s %9s %9s %9s %9s %10s", "hidden", "shown ms", "hidden ms", "saved ms", "noise +-", "profiler"));
        for (Comparison c : results) {
            lines.add(String.format(Locale.ROOT, "  %-48s %9.2f %9.2f %9.2f %9.2f %10.2f", c.what(), c.offMs(), c.onMs(), c.savedMs(), c.noiseMs(), c.predictedMs()));
        }
        lines.add("");
        lines.add("How to read it: \"saved\" is measured by switching hiding on and off; \"noise\" is how much it moved between");
        lines.add("blocks of the same setting, so a saving smaller than the noise means nothing. \"profiler\" is the CPU time the");
        lines.add("profiler gave that type; under shaders the real saving is usually larger.");
        lines.add("");
        lines.add("Freezing (prototype): " + onClient(RenderFilter::status));
        lines.add("Conditions: " + profile.header());
        lines.add(String.format(Locale.ROOT, "Camera at %.1f %.1f %.1f; zone %d blocks around it; %d blocks of %d s per comparison, %d s settle after each switch.",
            at.x, at.y, at.z, o.radius(), o.blocks(), o.blockSeconds(), o.settleSeconds()));
        lines.add("");
        lines.add("Block means (ms), shown | hidden:");
        for (Comparison c : results) lines.add("  " + c.what() + ": " + fmt(c.offBlocks()) + " | " + fmt(c.onBlocks()));
        lines.add("");
        lines.add("Profile with nothing hidden:");
        lines.addAll(profile.table(Integer.MAX_VALUE));
        lines.add("");
        lines.add(RenderProfiler.Report.CAVEAT);
        Path dir = Minecraft.getInstance().gameDirectory.toPath().resolve("renderfilter");
        Files.createDirectories(dir);
        Path file = dir.resolve("test-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".txt");
        Files.write(file, lines);
        return new Result(file, summary, profile, results);
    }

    private static String fmt(List<Double> xs) {
        return xs.stream().map(d -> String.format(Locale.ROOT, "%.3f", d)).toList().toString();
    }

    private static double mean(List<Double> xs) {
        return xs.stream().mapToDouble(d -> d).average().orElse(Double.NaN);
    }

    // ------------------------------------------------------------------ Helpers

    /** Waits, stopping the test if the camera moves (the numbers would no longer compare the same view). */
    private static void sleep(long millis, Vec3 start) {
        long until = System.currentTimeMillis() + millis;
        while (System.currentTimeMillis() < until) {
            try {
                Thread.sleep(Math.min(250, Math.max(1, until - System.currentTimeMillis())));
            } catch (InterruptedException e) {
                throw new Stopped("interrupted");
            }
            checkStill(start);
        }
    }

    private static void checkStill(Vec3 start) {
        Minecraft mc = Minecraft.getInstance();
        Vec3 now = onClient(() -> mc.level == null ? null : mc.gameRenderer.getMainCamera().getPosition());
        if (now == null) throw new Stopped("left the world");
        if (now.distanceTo(start) > 1.5) throw new Stopped("the camera moved, so the view changed; stand still and run it again");
    }

    static <T> T onClient(Supplier<T> what) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.isSameThread()) return what.get();
        try {
            return mc.submit(what).get(60, TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException e) {
            if (e.getCause() instanceof RuntimeException cause) throw cause;
            throw new IllegalStateException(e.getCause());
        } catch (Exception e) {
            throw new IllegalStateException("The game's thread didn't answer", e);
        }
    }

    private static void tell(String message) {
        RenderFilter.LOGGER.info(message);
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (mc.player != null) mc.player.displayClientMessage(Component.literal(message), false);
        });
    }
}
