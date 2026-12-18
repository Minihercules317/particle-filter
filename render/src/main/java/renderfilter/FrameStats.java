package renderfilter;

import java.util.Arrays;

/**
 * Records frame times (from the start of one frame to the start of the next) while a measurement runs, and sums
 * them up. Called on the render thread only.
 */
public final class FrameStats {

    private static long last;
    private static long[] times = new long[0];
    private static int count;
    private static boolean recording;

    private FrameStats() {}

    /** At the start of every frame. */
    public static void onFrame() {
        long now = System.nanoTime();
        if (recording && last != 0 && count < times.length) times[count++] = now - last;
        last = now;
    }

    public static void start(int maxFrames) {
        times = new long[maxFrames];
        count = 0;
        last = 0;
        recording = true;
    }

    public static Result stop() {
        recording = false;
        return Result.of(Arrays.copyOf(times, count));
    }

    public record Result(int frames, double seconds, double avgFps, double meanMs, double p50Ms, double p95Ms, double p99Ms,
                         double onePercentLowFps) {

        static Result of(long[] frameNanos) {
            if (frameNanos.length == 0) return new Result(0, 0, 0, 0, 0, 0, 0, 0);
            long[] sorted = frameNanos.clone();
            Arrays.sort(sorted);
            long total = 0;
            for (long t : sorted) total += t;
            double seconds = total / 1e9;
            double meanMs = total / 1e6 / sorted.length;
            // 1% low: average FPS over the slowest 1% of frames.
            int worst = Math.max(1, sorted.length / 100);
            long worstTotal = 0;
            for (int i = sorted.length - worst; i < sorted.length; i++) worstTotal += sorted[i];
            return new Result(sorted.length, seconds, sorted.length / seconds, meanMs, pct(sorted, 50), pct(sorted, 95),
                pct(sorted, 99), worst / (worstTotal / 1e9));
        }

        private static double pct(long[] sorted, int p) {
            int i = (int) Math.ceil(p / 100.0 * sorted.length) - 1;
            return sorted[Math.max(0, Math.min(sorted.length - 1, i))] / 1e6;
        }

        public String line() {
            return String.format(java.util.Locale.ROOT, "%d frames in %.1f s: %.1f FPS avg, %.1f FPS 1%% low, frame ms mean %.2f p50 %.2f p95 %.2f p99 %.2f",
                frames, seconds, avgFps, onePercentLowFps, meanMs, p50Ms, p95Ms, p99Ms);
        }
    }
}
