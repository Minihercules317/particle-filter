package filtercore.config;

/**
 * What counts as inside a zone's box. Saved zones ({@link Zone}), the compiled rules on each kind's hot path and the
 * rules looked up ahead all ask this, so they agree: a box holds the blocks from its min corner up to, but not
 * including, its max corner, so a point on a far face is outside.
 */
public final class ZoneBounds {

    private ZoneBounds() {}

    /** True if the point (x, y, z) is inside the box from (minX, minY, minZ) up to (maxX, maxY, maxZ), max excluded. */
    public static boolean contains(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, double x, double y, double z) {
        return x >= minX && x < maxX && y >= minY && y < maxY && z >= minZ && z < maxZ;
    }
}
