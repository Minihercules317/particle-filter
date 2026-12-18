package particlefilter.config;

/**
 * The colors zones are drawn in, in the world and in the menu, and the blending that brightens or dims them. Beside
 * {@link Zone}, whose {@code color} is an index into {@link #PALETTE} chosen by {@code PfConfig.assignColors}.
 */
public final class ZoneColors {

    /**
     * Zone outline colors, one per zone, picked so that touching zones differ. The first is the original orange.
     * Saved zones store an index into it, so the order stays and its length is {@link Zone#COLOR_COUNT}.
     */
    public static final int[] PALETTE = {
        0xFFFF8C1A, 0xFF4C8DFF, 0xFF5BE06B, 0xFFFF5FB0, 0xFFA77BFF, 0xFFF5D040, 0xFFFF4D4D, 0xFFC8D0DA
    };
    /** Outline of a zone that Here would create; not one of {@link #PALETTE}. */
    public static final int NEW_ZONE = 0xFF40E6FF;

    private ZoneColors() {}

    /** The color of [zone]'s outline in the world, also used for it in the menu. */
    public static int of(Zone zone) {
        return PALETTE[zone.color == null ? 0 : Math.floorMod(zone.color, PALETTE.length)];
    }

    /** Blends two ARGB colors; [t] = 0 gives [from], 1 gives [to]. */
    public static int mix(int from, int to, float t) {
        t = Math.max(0, Math.min(1, t));
        int a = channel(from >>> 24, to >>> 24, t);
        int r = channel(from >> 16 & 0xFF, to >> 16 & 0xFF, t);
        int g = channel(from >> 8 & 0xFF, to >> 8 & 0xFF, t);
        int b = channel(from & 0xFF, to & 0xFF, t);
        return a << 24 | r << 16 | g << 8 | b;
    }

    private static int channel(int from, int to, float t) {
        return Math.round(from + (to - from) * t);
    }
}
