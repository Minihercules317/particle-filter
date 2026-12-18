package particlefilter.scan;

import particlefilter.config.IntSetting;
import particlefilter.config.PfConfig;

/**
 * Particle Filter's own settings: the Scan page's and Here's. A section of the config ({@link PfConfig#section}),
 * saved at the top level of the file, where 1.3.0 reads them.
 */
public final class ScanSettings {

    /** How long a scan on the Scan page records, in seconds. */
    public static final IntSetting SECONDS = new IntSetting(1, 60, 3);
    /** How far apart spots where a particle appeared may be and still count as one source, in blocks. */
    public static final IntSetting SOURCE_DISTANCE = new IntSetting(1, 32, 6);
    /** How far from its center a scan on the Scan page records, in blocks. Minecraft rarely creates particles past 32. */
    public static final IntSetting RADIUS = new IntSetting(1, 32, 6);
    /** Most zones Here makes for one particle, one per source, for its busiest sources. */
    public static final IntSetting MAX_ZONES = new IntSetting(1, 32, 8);
    /**
     * How much of the smaller of two zones fitted by a scan must overlap the other for them to merge, in percent. At 0,
     * zones touching face to face merge too.
     */
    public static final IntSetting MERGE_PERCENT = new IntSetting(0, 100, 50);

    /** The settings as saved, in the order 1.3.0 wrote them. */
    static final class Values implements PfConfig.SectionValues {
        Integer scanSeconds = SECONDS.defaultValue();
        Integer sourceDistance = SOURCE_DISTANCE.defaultValue();
        Integer mergePercent = MERGE_PERCENT.defaultValue();
        Integer scanRadius = RADIUS.defaultValue();
        Integer maxZones = MAX_ZONES.defaultValue();
        /** Whether the Scan page's Zone options are expanded. */
        Boolean zoneOptionsOpen = false;

        @Override
        public void normalize() {
            scanSeconds = SECONDS.read(scanSeconds);
            sourceDistance = SOURCE_DISTANCE.read(sourceDistance);
            mergePercent = MERGE_PERCENT.read(mergePercent);
            scanRadius = RADIUS.read(scanRadius);
            maxZones = MAX_ZONES.read(maxZones);
            if (zoneOptionsOpen == null) zoneOptionsOpen = false;
        }
    }

    private static final PfConfig.Section<Values> SECTION = PfConfig.section("particlefilter", Values.class, true);

    private ScanSettings() {}

    /** Adds the section before the config is loaded, so its defaults are written with the rest. */
    public static void register() {
        // Adding happens when this class is first used; nothing else to do.
    }

    private static Values values() {
        return SECTION.get();
    }

    public static int scanSeconds() {
        return values().scanSeconds;
    }

    public static void setScanSeconds(int seconds) {
        values().scanSeconds = SECONDS.clamp(seconds);
        SECTION.save();
    }

    /** How far from what you look at a scan on the Scan page records, in blocks. */
    public static int scanRadius() {
        return values().scanRadius;
    }

    public static void setScanRadius(int blocks) {
        values().scanRadius = RADIUS.clamp(blocks);
        SECTION.save();
    }

    /** Most zones Here makes for one particle. */
    public static int maxZones() {
        return values().maxZones;
    }

    public static void setMaxZones(int zones) {
        values().maxZones = MAX_ZONES.clamp(zones);
        SECTION.save();
    }

    /** Whether the Scan page shows its Zone options. */
    public static boolean zoneOptionsOpen() {
        return values().zoneOptionsOpen;
    }

    public static void setZoneOptionsOpen(boolean open) {
        values().zoneOptionsOpen = open;
        SECTION.save();
    }

    /** Spots where a particle appeared at most this many blocks apart are one source (Scan page, Here). */
    public static int sourceDistance() {
        return values().sourceDistance;
    }

    public static void setSourceDistance(int blocks) {
        values().sourceDistance = SOURCE_DISTANCE.clamp(blocks);
        SECTION.save();
    }

    /** Zones fitted by a scan merge when at least this percent of the smaller one overlaps the other. */
    public static int mergePercent() {
        return values().mergePercent;
    }

    public static void setMergePercent(int percent) {
        values().mergePercent = MERGE_PERCENT.clamp(percent);
        SECTION.save();
    }
}
