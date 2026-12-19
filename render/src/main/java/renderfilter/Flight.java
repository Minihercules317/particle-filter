package renderfilter;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Flies the camera along a fixed path, for measuring frame times while moving ({@link AutoTest#fly}): the player is
 * put at the path's point for the time since the flight started, every frame, so the camera moves smoothly whatever the
 * frame rate, and the same path plays the same way in every run. The player must be flying (creative); its own
 * movement is overridden, and the server follows the client's positions, loading chunks on the way.
 */
public final class Flight {

    /** Where the camera is [t] seconds into a lap, and where it looks; laps repeat every [seconds]. */
    public interface Path {
        Vec3 at(double t);

        float yaw(double t);

        float pitch(double t);

        double seconds();

        String describe();
    }

    private static volatile Path path;
    private static long startNanos;

    private Flight() {}

    /**
     * Circles [center] at [radius] blocks, [height] blocks above it, at [speed] blocks per second, always looking at
     * the center: what is there stays in view while the distance to each thing changes.
     */
    public static Path orbit(Vec3 center, double radius, double height, double speed) {
        double seconds = 2 * Math.PI * radius / speed;
        float pitch = (float) Math.toDegrees(Math.atan2(height, radius));
        return new Path() {
            private double angle(double t) {
                return 2 * Math.PI * (t % seconds) / seconds;
            }

            @Override
            public Vec3 at(double t) {
                double a = angle(t);
                return center.add(Math.cos(a) * radius, height, Math.sin(a) * radius);
            }

            @Override
            public float yaw(double t) {
                Vec3 to = center.subtract(at(t));
                return (float) Math.toDegrees(Math.atan2(-to.x, to.z));
            }

            @Override
            public float pitch(double t) {
                return pitch;
            }

            @Override
            public double seconds() {
                return seconds;
            }

            @Override
            public String describe() {
                return String.format(java.util.Locale.ROOT, "orbit of %.0f blocks, %.0f above, %.0f blocks/s (%.1f s a lap)", radius, height, speed, seconds);
            }
        };
    }

    /**
     * From [from], [height] blocks up, straight out [length] blocks towards [yaw] and back again at [speed] blocks per
     * second, looking where it goes: things leave the view and the loaded area, then come back.
     */
    public static Path outAndBack(Vec3 from, float yaw, double length, double height, double speed) {
        double leg = length / speed;
        Vec3 dir = new Vec3(-Math.sin(Math.toRadians(yaw)), 0, Math.cos(Math.toRadians(yaw)));
        Vec3 start = from.add(0, height, 0);
        return new Path() {
            private boolean out(double t) {
                return t % (2 * leg) < leg;
            }

            @Override
            public Vec3 at(double t) {
                double s = t % (2 * leg);
                double d = (s < leg ? s : 2 * leg - s) * speed;
                return start.add(dir.scale(d));
            }

            @Override
            public float yaw(double t) {
                return out(t) ? yaw : yaw + 180;
            }

            @Override
            public float pitch(double t) {
                return 15;
            }

            @Override
            public double seconds() {
                return 2 * leg;
            }

            @Override
            public String describe() {
                return String.format(java.util.Locale.ROOT, "out %.0f blocks and back, %.0f up, %.0f blocks/s (%.1f s a lap)", length, height, speed, 2 * leg);
            }
        };
    }

    /** Starts flying [p] from its beginning. */
    public static void start(Path p) {
        startNanos = System.nanoTime();
        path = p;
    }

    public static void stop() {
        path = null;
    }

    public static boolean flying() {
        return path != null;
    }

    /** Seconds since the flight started. */
    public static double elapsed() {
        return (System.nanoTime() - startNanos) / 1e9;
    }

    /** At the start of every frame: puts the player where the path is now, old and new position alike (no blending). */
    public static void onFrame() {
        Path p = path;
        if (p == null) return;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            path = null;
            return;
        }
        double t = elapsed();
        Vec3 at = p.at(t);
        float yaw = p.yaw(t), pitch = p.pitch(t);
        player.getAbilities().flying = true;
        player.setDeltaMovement(Vec3.ZERO);
        player.setPos(at.x, at.y, at.z);
        player.setYRot(yaw);
        player.setXRot(pitch);
        player.setYHeadRot(yaw);
        player.setOldPosAndRot();
        player.yHeadRotO = yaw;
    }
}
