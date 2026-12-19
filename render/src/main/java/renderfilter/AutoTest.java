package renderfilter;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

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

        private static double spread(List<Double> xs) {
            return xs.stream().mapToDouble(d -> d).max().orElse(0) - xs.stream().mapToDouble(d -> d).min().orElse(0);
        }
    }

    public record Result(Path file, String summary, RenderProfiler.Report profile, List<Comparison> comparisons) {}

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

    private static final class Stopped extends RuntimeException {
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
