package filtercore.config;

import filtercore.api.FilterKind;
import filtercore.api.EntryPattern;
import filtercore.world.WorldKey;
import net.minecraft.core.BlockPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Persistent settings in config/filtercore.json (read once from particlefilter.json, Particle Filter's file before the
 * split, see {@link #load(Path, Path)}). Only used on the client thread; the filters' hot paths (a particle
 * spawning, a block entity being drawn) read each kind's compiled rules instead ({@code KindRules}), which a
 * {@link #onRulesChanged} listener rebuilds.
 *
 * Entries are kept per {@link FilterKind}, Everywhere and in each zone ({@link Entries}). They are
 * {@link EntryPattern}s; particle entries are particle type ids ("ae2:energy_fx") or, for particles a mod creates
 * without a type, class names, optionally with the block they were made from after "@", and "mod:*", "*@block",
 * "*@mod:*" or "*@#tag" for groups. Block entries from before 1.3.0 ("geore:*" under "Hide block") are read once and
 * turned into "*@" entries ({@link EntryPattern#everythingFrom}).
 *
 * Every kind has two lists: switched on (applied) and switched off (kept in the menu but not applied). Off entries
 * live in separate fields so versions that don't know them never hide them.
 *
 * This class keeps the settings and decides when they are saved. {@link ConfigData} is the file's shape,
 * {@link ConfigFile} reads and writes it, and {@link ConfigSection} holds a module's own settings in it.
 */
public final class CoreConfig {

    /** Size of zones made with New zone; the block at the player's feet is the bottom layer. */
    public static final int NEW_ZONE_WIDTH = 9;
    public static final int NEW_ZONE_HEIGHT = 5;
    public static final int NEW_ZONE_LENGTH = 9;

    /**
     * The menu window's position and size in GUI pixels, as the player left it. Screens fit it to the screen they
     * open on, since the GUI scale or game window may have changed since.
     */
    public record Window(int x, int y, int width, int height) {
        boolean valid() {
            return width > 0 && height > 0;
        }
    }

    /** The core's log name; a logger of its own so the config code runs without the game (unit tests). */
    private static final Logger LOGGER = LoggerFactory.getLogger("Filter Core");
    private static Path file;

    private static ConfigData data = new ConfigData();
    /**
     * Set when the file existed but couldn't be read and couldn't be backed up either. The in-memory defaults are
     * used, but nothing is written until the next {@link #load}, so the unreadable file is never overwritten.
     */
    private static boolean saveBlocked;
    /** While above 0, saves wait: see {@link #batch} and {@link #unsaved}. */
    private static int saveHolds;
    /** While above 0, the rules listeners wait: see {@link #batch}. */
    private static int batches;
    /** The rules changed inside a {@link #batch}. */
    private static boolean rulesPending;
    /** A save was asked for while saves were held, or the last save failed: the file is behind the settings. */
    private static boolean savePending;
    /** True from a failed save until one works again. */
    private static boolean saveFailing;
    /** While {@link #saveFailing}: when {@link #flush} may try again, on {@link #clock}. */
    private static long retryAt;
    private static final List<Runnable> saveFailedListeners = new CopyOnWriteArrayList<>();

    /** After a failed save, how long {@link #flush} waits before trying again; the next change tries at once. */
    static final long RETRY_NANOS = TimeUnit.SECONDS.toNanos(5);

    /** The time retries are measured with; tests swap it. */
    static LongSupplier clock = System::nanoTime;
    /** Goes up with every change, so screens can tell when what they worked out from the settings is out of date. */
    private static int revision;
    private static final List<Runnable> rulesListeners = new CopyOnWriteArrayList<>();
    private static final List<Consumer<Zone>> handEditListeners = new CopyOnWriteArrayList<>();
    /** Answers "#tag" entries when hiding a group drops the entries it covers; none until the game installs its own. */
    private static Supplier<EntryPattern.TagCheck> tagSource = () -> EntryPattern.TagCheck.NONE;

    private CoreConfig() {}

    /**
     * Calls [listener] after the rules, zones or Active rules change: on {@link #load} and on every {@link #changed},
     * in the order listeners were added; for changes made in a {@link #batch}, once at its end. Other settings don't
     * call it. Returns what removes it again.
     */
    public static Runnable onRulesChanged(Runnable listener) {
        rulesListeners.add(listener);
        return () -> rulesListeners.remove(listener);
    }

    /**
     * Calls [listener] when saving starts failing, once until a save works again; the changes still apply in the game,
     * and saving is retried ({@link #flush}). Returns what removes it again.
     */
    public static Runnable onSaveFailed(Runnable listener) {
        saveFailedListeners.add(listener);
        return () -> saveFailedListeners.remove(listener);
    }

    /** True while the file is behind the settings because saving failed. */
    public static boolean isSaveFailing() {
        return saveFailing;
    }

    /** Where block tags come from when hiding a group drops the narrower entries it covers. */
    public static void setTagSource(Supplier<EntryPattern.TagCheck> source) {
        tagSource = source;
    }

    /**
     * Calls [listener] with each zone moved or resized by hand in the zone editor, before it is saved: a scan stops
     * fitting such a zone. Returns what removes it again.
     */
    public static Runnable onZoneEditedByHand(Consumer<Zone> listener) {
        handEditListeners.add(listener);
        return () -> handEditListeners.remove(listener);
    }

    /** Saves [zone], moved or resized by hand: tells the {@link #onZoneEditedByHand} listeners, then {@link #changed}. */
    public static void zoneEditedByHand(Zone zone) {
        for (Consumer<Zone> listener : handEditListeners) listener.accept(zone);
        changed();
    }

    private static void rulesChanged() {
        if (batches > 0) {
            rulesPending = true;
            return;
        }
        rulesPending = false;
        for (Runnable listener : rulesListeners) listener.run();
    }

    /** Increases whenever a setting, rule or zone changes. */
    public static int revision() {
        return revision;
    }

    /**
     * Runs [changes], writing the file and telling the {@link #onRulesChanged} listeners once at the end instead of after
     * each change, so the compiled rules never show a change half made.
     */
    public static void batch(Runnable changes) {
        saveHolds++;
        batches++;
        try {
            changes.run();
        } finally {
            batches--;
            saveHolds--;
            if (saveHolds == 0 && savePending) {
                savePending = false;
                save();
            }
            if (batches == 0 && rulesPending) rulesChanged();
        }
    }

    /**
     * Runs [changes] without writing them to the file, for live previews such as a slider being dragged or typing a
     * zone name: they apply in the game at once, and the next save or {@link #flush} writes them.
     */
    public static void unsaved(Runnable changes) {
        saveHolds++;
        try {
            changes.run();
        } finally {
            saveHolds--;
        }
    }

    /**
     * Writes changes made with {@link #unsaved} that nothing has saved yet, and retries a failed save once
     * {@link #RETRY_NANOS} have passed. Called when a menu screen closes and on client ticks while none is open, so a
     * cut-off slider drag, a typed zone name or a save that failed is never lost.
     */
    public static void flush() {
        if (saveHolds > 0 || !savePending) return;
        if (saveFailing && clock.getAsLong() - retryAt < 0) return;
        writeFile();
    }

    public static void load(Path path) {
        load(path, null);
    }

    /**
     * Loads [path], the core's own file. While it doesn't exist yet (the first start with Filter Core), the settings
     * are read from [oldFile] instead, Particle Filter's file from before the split, and saved to [path]. [oldFile] is
     * never written, so going back to Particle Filter 1.3.0 still finds its rules and zones there (but not those made
     * after the move). Null [oldFile]: there is none.
     */
    public static void load(Path path, Path oldFile) {
        file = path;
        savePending = false;
        saveFailing = false;
        boolean moving = oldFile != null && Files.notExists(path) && Files.exists(oldFile);
        if (moving) LOGGER.info("First start of {}: reading the settings from {}, which is left as it is", path.getFileName(), oldFile.getFileName());
        ConfigFile.Loaded loaded = ConfigFile.read(moving ? oldFile : file);
        data = loaded.data();
        saveBlocked = !loaded.safeToSave();
        assignColors(data.zones);
        save(); // writes defaults on first run and upgrades older formats
        rulesChanged();
    }

    /** The settings as loaded, for {@link ConfigSection}. */
    static ConfigData data() {
        return data;
    }

    /** Writes the settings, or waits while saves are held ({@link #batch}, {@link #unsaved}). */
    static void save() {
        revision++;
        if (saveHolds > 0) {
            savePending = true;
            return;
        }
        writeFile();
    }

    /**
     * Writes the settings to the file. If that fails, the file stays as it was and is marked behind: the next change
     * or a {@link #flush} after {@link #RETRY_NANOS} tries again, and the {@link #onSaveFailed} listeners are told
     * the first time.
     */
    private static void writeFile() {
        savePending = false;
        if (saveBlocked) {
            LOGGER.error("Not saving {}: it couldn't be read or backed up when it was loaded", file);
            return;
        }
        IOException error = ConfigFile.write(file, data);
        if (error == null) {
            if (saveFailing) LOGGER.info("Saved {} again", file);
            saveFailing = false;
            return;
        }
        savePending = true;
        retryAt = clock.getAsLong() + RETRY_NANOS;
        if (saveFailing) {
            LOGGER.debug("Still couldn't save {}", file, error);
            return;
        }
        saveFailing = true;
        LOGGER.error("Couldn't save {}; the changes apply until the game closes, and saving is tried again", file, error);
        for (Runnable listener : saveFailedListeners) listener.run();
    }

    /** Saves and tells the rules listeners. Call after any change, including direct edits to a {@link Zone}. */
    public static void changed() {
        assignColors(data.zones);
        save();
        rulesChanged();
    }

    // ---- which rules apply ----

    public static FilterMode mode() {
        return data.mode;
    }

    public static void setMode(FilterMode mode) {
        data.mode = mode;
        changed();
    }

    // ---- settings from the mod list's Config screen ----

    /** Walking with the movement keys while a Filter Core screen is open. */
    public static boolean walkInMenu() {
        return data.walkInMenu;
    }

    public static void setWalkInMenu(boolean on) {
        data.walkInMenu = on;
        save();
    }

    /** Lines from the crosshair to each zone's center, drawn with the outlines. */
    public static boolean zoneTracers() {
        return data.zoneTracers;
    }

    public static void setZoneTracers(boolean on) {
        data.zoneTracers = on;
        save();
    }

    // ---- the menu window ----

    /** Where the player last moved and resized the menu window; null for the default. */
    public static Window window() {
        return data.window;
    }

    /** Remembers the menu window's place; null goes back to the default. */
    public static void setWindow(Window window) {
        if (java.util.Objects.equals(window, data.window)) return;
        data.window = window;
        save();
    }

    // ---- entry lists: hide adds or switches on, remove deletes, setOn moves between the on and off lists ----

    /**
     * Adds [entry] to [on]; narrower entries of [kind] it covers ("geore:sparkle" under "geore:*") go, as they'd change
     * nothing.
     */
    private static void hide(FilterKind kind, List<String> on, List<String> off, String entry) {
        EntryPattern.TagCheck tags = tagSource.get();
        on.removeIf(e -> !e.equals(entry) && EntryPattern.covers(kind, entry, e, tags));
        off.removeIf(e -> EntryPattern.covers(kind, entry, e, tags));
        if (!on.contains(entry)) on.add(entry);
        changed();
    }

    private static void remove(List<String> on, List<String> off, String entry) {
        on.remove(entry);
        off.remove(entry);
        changed();
    }

    private static void setOn(List<String> on, List<String> off, String entry, boolean active) {
        if (!on.contains(entry) && !off.contains(entry)) return; // deleted meanwhile
        on.remove(entry);
        off.remove(entry);
        (active ? on : off).add(entry);
        changed();
    }

    /**
     * Moves [entry] from one kind's lists to [kind]'s, [on] and [off], switched on or off as it was. Switched off it hides
     * nothing, so it doesn't drop narrower entries as adding it with {@link #hide} would.
     */
    private static void move(List<String> fromOn, List<String> fromOff, String entry, FilterKind kind, List<String> on, List<String> off) {
        boolean wasOn = fromOn.remove(entry);
        if (!fromOff.remove(entry) && !wasOn) return; // deleted meanwhile
        if (wasOn) {
            hide(kind, on, off, entry);
        } else {
            if (!on.contains(entry) && !off.contains(entry)) off.add(entry);
            changed();
        }
    }

    // ---- hidden everywhere ----

    /** [kind]'s entries hidden everywhere, switched on. */
    public static List<String> hiddenEverywhere(FilterKind kind) {
        return List.copyOf(data.on(kind));
    }

    /** [kind]'s entries listed under Everywhere but switched off. */
    public static List<String> disabledEverywhere(FilterKind kind) {
        return List.copyOf(data.off(kind));
    }

    public static boolean isHiddenEverywhere(FilterKind kind, String entry) {
        return data.on(kind).contains(entry);
    }

    /**
     * A switched-on everywhere entry of [kind] other than [entry] that covers it ("*@#c:ores" for "*@minecraft:iron_ore"),
     * whatever Active rules is set to; null if none.
     */
    public static String everywhereRuleCovering(FilterKind kind, String entry, EntryPattern.TagCheck tags) {
        for (String e : data.on(kind)) if (!e.equals(entry) && EntryPattern.covers(kind, e, entry, tags)) return e;
        return null;
    }

    /** Hiding adds [entry] (or switches it back on); showing deletes it. A zone-only entry is never added. */
    public static void setHiddenEverywhere(FilterKind kind, String entry, boolean hidden) {
        if (hidden && EntryPattern.isZoneOnly(kind, entry)) return;
        if (hidden) hide(kind, data.on(kind), data.off(kind), entry);
        else remove(data.on(kind), data.off(kind), entry);
    }

    /** Deletes every Everywhere entry of [kind] [which] accepts, switched on or off, e.g. those a folder of scan results owns. */
    public static void showEverywhere(FilterKind kind, Predicate<String> which) {
        data.on(kind).removeIf(which);
        data.off(kind).removeIf(which);
        changed();
    }

    /** Switches an Everywhere entry on or off, keeping it listed. A zone-only entry is never added. */
    public static void setEverywhereOn(FilterKind kind, String entry, boolean on) {
        if (EntryPattern.isZoneOnly(kind, entry)) return;
        setOn(data.on(kind), data.off(kind), entry, on);
    }

    /** Moves an Everywhere entry of [from] to [to], switched on or off as it was. A zone-only entry stays. */
    public static void moveEverywhere(FilterKind from, String entry, FilterKind to) {
        if (EntryPattern.isZoneOnly(to, entry)) return;
        move(data.on(from), data.off(from), entry, to, data.on(to), data.off(to));
    }

    // ---- zones ----

    public static List<Zone> zones() {
        return List.copyOf(data.zones);
    }

    public static Zone zoneById(String id) {
        if (id == null) return null;
        return data.zones.stream().filter(z -> z.id.equals(id)).findFirst().orElse(null);
    }

    /** Moves the zones of the world [from] to the world [to] and saves; returns how many moved. */
    public static int moveZones(String from, String to) {
        if (from.equals(to)) return 0;
        int moved = 0;
        for (Zone zone : data.zones) {
            if (!zone.world.equals(from)) continue;
            zone.world = to;
            moved++;
        }
        if (moved > 0) changed();
        return moved;
    }

    /** Moves a save's zones from the key they had before 1.3.0 when the player joins it ({@link WorldKey#legacyKey}). */
    public static void onWorldChange(WorldKey.Change change) {
        if (!change.worldChanged() || change.legacyKey() == null) return;
        int moved = moveZones(change.legacyKey(), change.world());
        if (moved > 0) LOGGER.info("Moved {} zones from world name \"{}\" to save folder \"{}\"", moved, change.legacyKey(), change.world());
    }

    public static boolean isInCurrentWorld(Zone zone) {
        return zone.world.equals(WorldKey.world()) && zone.dimension.equals(WorldKey.dimension());
    }

    /** Zones in the world and dimension the player is in now. */
    public static List<Zone> zonesHere() {
        if (!WorldKey.inWorld()) return List.of();
        return data.zones.stream().filter(CoreConfig::isInCurrentWorld).toList();
    }

    /** A new zone in the current world, not yet added. Null when not in a world. */
    private static Zone newZone() {
        if (!WorldKey.inWorld()) return null;
        Zone zone = new Zone();
        zone.world = WorldKey.world();
        zone.dimension = WorldKey.dimension();
        zone.name = nextZoneName();
        return zone;
    }

    /** Creates and adds a default-sized zone centered on [feet], with [feet] as its bottom layer. Null when not in a world. */
    public static Zone createZone(BlockPos feet) {
        Zone zone = newZone();
        if (zone == null) return null;
        zone.x = feet.getX();
        zone.y = feet.getY();
        zone.z = feet.getZ();
        zone.width = NEW_ZONE_WIDTH;
        zone.height = NEW_ZONE_HEIGHT;
        zone.length = NEW_ZONE_LENGTH;
        return add(zone);
    }

    /** Creates and adds a zone covering the given blocks. Null when not in a world. */
    public static Zone createZone(int minX, int minY, int minZ, int width, int height, int length) {
        Zone zone = newZone();
        if (zone == null) return null;
        zone.setBox(minX, minY, minZ, width, height, length);
        return add(zone);
    }

    private static Zone add(Zone zone) {
        data.zones.add(zone);
        changed();
        return zone;
    }

    private static String nextZoneName() {
        for (int n = 1; ; n++) {
            String name = "Zone " + n;
            if (data.zones.stream().noneMatch(z -> z.name.equals(name))) return name;
        }
    }

    public static void deleteZone(Zone zone) {
        data.zones.remove(zone);
        changed();
    }

    public static boolean isHiddenInZone(Zone zone, FilterKind kind, String entry) {
        return zone.on(kind).contains(entry);
    }

    /** Hiding adds [entry] to [zone] (or switches it back on); showing deletes it. */
    public static void setHiddenInZone(Zone zone, FilterKind kind, String entry, boolean hidden) {
        if (hidden) hide(kind, zone.on(kind), zone.off(kind), entry);
        else remove(zone.on(kind), zone.off(kind), entry);
    }

    /** Deletes every [kind] entry of [zone] that [which] accepts, switched on or off. */
    public static void showInZone(Zone zone, FilterKind kind, Predicate<String> which) {
        zone.on(kind).removeIf(which);
        zone.off(kind).removeIf(which);
        changed();
    }

    public static void setZoneEntryOn(Zone zone, FilterKind kind, String entry, boolean on) {
        setOn(zone.on(kind), zone.off(kind), entry, on);
    }

    /** Moves [zone]'s entry of [from] to [to], switched on or off as it was. */
    public static void moveInZone(Zone zone, FilterKind from, String entry, FilterKind to) {
        move(zone.on(from), zone.off(from), entry, to, zone.on(to), zone.off(to));
    }

    // ---- outline colors ----

    /**
     * Gives every zone without a color, or with the same color as an earlier zone it touches, the color least used
     * in its world among those its neighbours don't have. Earlier zones keep theirs, so colors rarely change.
     */
    static void assignColors(List<Zone> zones) {
        for (int i = 0; i < zones.size(); i++) {
            Zone zone = zones.get(i);
            boolean clash = zone.color == null || zone.color < 0 || zone.color >= Zone.COLOR_COUNT;
            for (int j = 0; j < i && !clash; j++) {
                Zone other = zones.get(j);
                clash = zone.color.equals(other.color) && zone.sameWorld(other) && zone.touches(other);
            }
            if (clash) zone.color = pickColor(zone, zones.subList(0, i));
        }
    }

    private static int pickColor(Zone zone, List<Zone> earlier) {
        int[] uses = new int[Zone.COLOR_COUNT];
        boolean[] neighbour = new boolean[Zone.COLOR_COUNT];
        for (Zone other : earlier) {
            if (!other.sameWorld(zone) || other.color == null) continue;
            uses[other.color]++;
            if (other.touches(zone)) neighbour[other.color] = true;
        }
        int best = -1;
        for (int c = 0; c < Zone.COLOR_COUNT; c++) {
            if (neighbour[c]) continue;
            if (best < 0 || uses[c] < uses[best]) best = c;
        }
        if (best >= 0) return best;
        // Every color touches this zone already: take the least used one.
        int least = 0;
        for (int c = 1; c < Zone.COLOR_COUNT; c++) if (uses[c] < uses[least]) least = c;
        return least;
    }
}
