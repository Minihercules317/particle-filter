package filtercore.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import filtercore.api.FilterKind;
import filtercore.api.EntryPattern;
import filtercore.world.WorldKey;
import net.minecraft.core.BlockPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.FileAttributeView;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFileAttributes;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Pattern;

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
 */
public final class CoreConfig {

    /** Size of zones made with New zone; the block at the player's feet is the bottom layer. */
    public static final int NEW_ZONE_WIDTH = 9;
    public static final int NEW_ZONE_HEIGHT = 5;
    public static final int NEW_ZONE_LENGTH = 9;

    /** The saved settings, as stored in the file. */
    static final class Data {
        List<String> hiddenParticles = new ArrayList<>();
        /** Before 1.3.0: blocks whose particles were hidden. Read once, moved to [hiddenParticles], never written again. */
        List<String> hiddenBlocks;
        List<Zone> zones = new ArrayList<>();
        /** Added in 1.1.0; older files lack it and older versions ignore it. */
        FilterMode mode = FilterMode.ALL;
        /** Added after 1.2.0, like the fields below: entries switched off in the menu. */
        List<String> disabledParticles = new ArrayList<>();
        /** Like [hiddenBlocks], for those switched off; moved to [disabledParticles]. */
        List<String> disabledBlocks;
        /** Settings from the mod list's Config screen. */
        Boolean walkInMenu = false;
        Boolean zoneTracers = false;
        /** Where the menu window was moved and resized to, in GUI pixels; null until it is. */
        Window window;
        /** Added after 1.3.0: Everywhere entries of every kind but particles, by kind id; null while none has any. */
        Map<String, Entries> everywhere;
        /** Members of the file this version doesn't read, written back as they were. */
        transient JsonObject unknown;
        /** Each section's settings, once read from the file; written back after the members above. */
        transient Map<Section<?>, Claimed> sections = new LinkedHashMap<>();

        /** [section]'s settings, read from the members nothing else read the first time it is asked for. */
        <T extends SectionValues> T section(Section<T> section) {
            Claimed claimed = sections.get(section);
            if (claimed == null) {
                if (unknown == null) unknown = new JsonObject();
                claimed = section.claim(unknown);
                sections.put(section, claimed);
            }
            return section.type.cast(claimed.values());
        }

        /** [kind]'s Everywhere entries switched on; the particle kind's are [hiddenParticles], as in 1.3.0. */
        List<String> on(FilterKind kind) {
            return Entries.isParticles(kind) ? hiddenParticles : kindEntries(kind).on;
        }

        /** [kind]'s Everywhere entries switched off. */
        List<String> off(FilterKind kind) {
            return Entries.isParticles(kind) ? disabledParticles : kindEntries(kind).off;
        }

        private Entries kindEntries(FilterKind kind) {
            return Entries.of(everywhere, kind, map -> everywhere = map);
        }

        /** Leaves kinds with nothing listed, here and in every zone, out of the file. */
        void dropEmptyKinds() {
            everywhere = Entries.withoutEmpty(everywhere);
            zones.forEach(Zone::dropEmptyKinds);
        }

        /** Fills defaults for fields missing from older or hand-edited files and puts values back in range. */
        void normalize() {
            if (hiddenParticles == null) hiddenParticles = new ArrayList<>();
            if (zones == null) zones = new ArrayList<>();
            if (mode == null) mode = FilterMode.ALL; // missing or unknown value
            if (disabledParticles == null) disabledParticles = new ArrayList<>();
            // A hand-edited list can hold nulls (Gson reads a trailing comma as one); nothing below expects them.
            hiddenParticles.removeIf(Objects::isNull);
            disabledParticles.removeIf(Objects::isNull);
            zones.removeIf(Objects::isNull);
            moveBlockEntries(hiddenBlocks, hiddenParticles);
            moveBlockEntries(disabledBlocks, disabledParticles);
            hiddenBlocks = disabledBlocks = null;
            everywhere = Entries.normalize(everywhere, hiddenParticles, disabledParticles);
            disabledParticles.removeAll(hiddenParticles);
            if (walkInMenu == null) walkInMenu = false;
            if (zoneTracers == null) zoneTracers = false;
            if (window != null && !window.valid()) window = null;
            zones.forEach(Zone::normalize);
            // Zones are found by id, so a zone copied in the file gets a new one; the first keeps it.
            Set<String> ids = new HashSet<>();
            for (Zone zone : zones) {
                while (!ids.add(zone.id)) zone.id = UUID.randomUUID().toString();
            }
        }

        /** Adds each block entry from before 1.3.0 to [particles] as the entry hiding everything made from it. */
        private static void moveBlockEntries(List<String> blocks, List<String> particles) {
            if (blocks == null) return;
            for (String block : blocks) {
                if (block == null || block.isBlank()) continue;
                String entry = EntryPattern.everythingFrom(block);
                if (!particles.contains(entry)) particles.add(entry);
            }
        }
    }

    /**
     * The menu window's position and size in GUI pixels, as the player left it. Screens fit it to the screen they
     * open on, since the GUI scale or game window may have changed since.
     */
    public record Window(int x, int y, int width, int height) {
        boolean valid() {
            return width > 0 && height > 0;
        }
    }

    // ---- sections: a module's own settings ----

    /** A module's settings, read from and written to the file by Gson. Fields left out of the file keep their defaults. */
    public interface SectionValues {
        /** Fills defaults for fields missing from older or hand-edited files and puts values back in range. */
        default void normalize() {}
    }

    /**
     * A module's settings in the file: an object under [id], or with [flat] its members at the top level (Particle
     * Filter's scan settings, where 1.3.0 reads them). Read the first time they are asked for after a load, from the
     * members nothing else read, so a module may add its section before or after the file is loaded. A section no
     * installed module adds is kept as it was.
     */
    public static final class Section<T extends SectionValues> {
        private final String id;
        private final Class<T> type;
        private final boolean flat;
        private final Set<String> members;

        private Section(String id, Class<T> type, boolean flat) {
            this.id = id;
            this.type = type;
            this.flat = flat;
            this.members = Set.copyOf(JsonMembers.of(type));
        }

        /** The settings as loaded; change their fields, then call {@link #save}. */
        public T get() {
            return data.section(this);
        }

        /** Writes the settings, or waits while saves are held ({@link #batch}, {@link #unsaved}). Not a rule change. */
        public void save() {
            CoreConfig.save();
        }

        /** Takes this section's members out of [unknown] and reads them; defaults where they can't be read. */
        private Claimed claim(JsonObject unknown) {
            JsonObject source = new JsonObject();
            if (flat) {
                for (String name : members) if (unknown.has(name)) source.add(name, unknown.remove(name));
            } else {
                JsonElement saved = unknown.remove(id);
                if (saved != null && saved.isJsonObject()) source = saved.getAsJsonObject();
                else if (saved != null) LOGGER.warn("The {} settings aren't an object; using their defaults: {}", id, saved);
            }
            T values;
            try {
                values = GSON.fromJson(source, type);
            } catch (RuntimeException e) {
                LOGGER.warn("Couldn't read the {} settings; using their defaults", id, e);
                values = GSON.fromJson(new JsonObject(), type);
            }
            values.normalize();
            return new Claimed(values, flat ? null : JsonMembers.unknown(source, members));
        }

        /** Adds the settings to the file's [tree], with the members of its own object it didn't read. */
        private void write(JsonObject tree, Claimed claimed) {
            JsonObject values = GSON.toJsonTree(claimed.values()).getAsJsonObject();
            if (flat) {
                JsonMembers.addMissing(tree, values);
            } else {
                JsonMembers.addMissing(values, claimed.unknown());
                tree.add(id, values);
            }
        }

        @Override
        public String toString() {
            return "section " + id;
        }
    }

    /** A section's settings as read, and the members of its object it didn't read. */
    private record Claimed(SectionValues values, JsonObject unknown) {}

    private static final Map<String, Section<?>> SECTIONS = new LinkedHashMap<>();

    /**
     * The section [id] with settings of [type], added the first time; asking again gives the same one. Throws if the id
     * or, for a flat section, a member is already taken by the config or another section.
     */
    public static synchronized <T extends SectionValues> Section<T> section(String id, Class<T> type, boolean flat) {
        Section<?> existing = SECTIONS.get(id);
        if (existing != null) {
            if (existing.type != type || existing.flat != flat) throw new IllegalArgumentException("Two sections with the id " + id);
            @SuppressWarnings("unchecked") Section<T> same = (Section<T>) existing;
            return same;
        }
        if (!SECTION_ID.matcher(id).matches()) throw new IllegalArgumentException("Not a valid section id: " + id);
        Set<String> taken = new HashSet<>(DATA_MEMBERS);
        taken.addAll(RETIRED_MEMBERS);
        for (Section<?> other : SECTIONS.values()) {
            if (other.flat) taken.addAll(other.members);
            else taken.add(other.id);
        }
        Section<T> section = new Section<>(id, type, flat);
        for (String name : flat ? section.members : Set.of(id)) {
            if (taken.contains(name)) throw new IllegalArgumentException("The member " + name + " of " + section + " is taken");
        }
        SECTIONS.put(id, section);
        return section;
    }

    /** Takes [section] out again, for tests: sections a module adds stay for the whole game. */
    static synchronized void removeSection(Section<?> section) {
        SECTIONS.remove(section.id, section);
    }

    private static synchronized List<Section<?>> sections() {
        return List.copyOf(SECTIONS.values());
    }

    private static final Pattern SECTION_ID = Pattern.compile("[a-z0-9_]+");

    /** The core's log name; a logger of its own so the config code runs without the game (unit tests). */
    private static final Logger LOGGER = LoggerFactory.getLogger("Filter Core");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    /** The members {@link Data} reads and writes. */
    private static final Set<String> DATA_MEMBERS = JsonMembers.of(Data.class);
    /** Members older versions wrote that are read no more, and dropped: a Diagnostic page's scan length (1.3.0 builds). */
    private static final Set<String> RETIRED_MEMBERS = Set.of("diagnosticSeconds");
    /**
     * The order 1.3.0 wrote its members in, kept so a file looks as it did; members it didn't have follow. The scan
     * settings, now the scan's own section ({@code ScanSettings}), are among them.
     */
    private static final List<String> MEMBER_ORDER_130 = List.of("hiddenParticles", "zones", "mode", "disabledParticles",
        "scanSeconds", "sourceDistance", "mergePercent", "scanRadius", "maxZones", "zoneOptionsOpen", "walkInMenu",
        "zoneTracers", "window");
    private static Path file;

    private static Data data = new Data();
    /**
     * Set when the file existed but couldn't be read and couldn't be backed up either. The in-memory defaults are
     * used, but nothing is written until the next {@link #load}, so the unreadable file is never overwritten.
     */
    private static boolean saveBlocked;
    /** While above 0, saves wait: see {@link #batch} and {@link #unsaved}. */
    private static int saveHolds;
    /** A save was asked for while saves were held, or the last save failed: the file is behind the settings. */
    private static boolean savePending;
    /** True from a failed save until one works again. */
    private static boolean saveFailing;
    /** While {@link #saveFailing}: when {@link #flush} may try again, on {@link #clock}. */
    private static long retryAt;
    private static final List<Runnable> saveFailedListeners = new CopyOnWriteArrayList<>();

    /**
     * How many times a save tries to replace the file before giving up for now. On Windows a virus scanner, search
     * indexer or sync client can hold the file open for a moment, and replacing it fails meanwhile; Minecraft's own
     * saves retry for the same reason ({@code Util.safeReplaceFile}).
     */
    static final int REPLACE_ATTEMPTS = 5;
    private static final long REPLACE_PAUSE_MS = 20;
    /** After a failed save, how long {@link #flush} waits before trying again; the next change tries at once. */
    static final long RETRY_NANOS = TimeUnit.SECONDS.toNanos(5);

    /** Puts the finished temporary file in place of the config file. Tests swap it for one that fails on purpose. */
    interface Replacer {
        void replace(Path temp, Path target) throws IOException;
    }

    static Replacer replacer = (temp, target) -> Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE);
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
     * in the order listeners were added. Other settings don't call it. Returns what removes it again.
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
        for (Runnable listener : rulesListeners) listener.run();
    }

    /** Increases whenever a setting, rule or zone changes. */
    public static int revision() {
        return revision;
    }

    /** Runs [changes], writing the file once at the end instead of after each change. */
    public static void batch(Runnable changes) {
        saveHolds++;
        try {
            changes.run();
        } finally {
            saveHolds--;
            if (saveHolds == 0 && savePending) {
                savePending = false;
                save();
            }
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
        Loaded loaded = read(moving ? oldFile : file);
        data = loaded.data();
        saveBlocked = !loaded.safeToSave();
        assignColors(data.zones);
        save(); // writes defaults on first run and upgrades older formats
        rulesChanged();
    }

    /** What [read] found: the settings, and whether the file may be overwritten by later saves. */
    record Loaded(Data data, boolean safeToSave) {}

    /**
     * The settings in [file], or the defaults if it is missing or empty. Saving replaces the file, so one that can't
     * be read (a typo from editing it by hand, say) is first copied next to it as <name>.broken-<time>.json. [file]
     * itself is never changed here.
     * If that copy fails too, the defaults are used but the result is marked unsafe to save.
     * Only a file known not to exist counts as missing; if its existence can't be determined it is treated as present.
     */
    static Loaded read(Path file) {
        if (Files.notExists(file)) return new Loaded(new Data(), true);
        try {
            Data loaded = parse(Files.readString(file));
            return new Loaded(loaded != null ? loaded : new Data(), true);
        } catch (Exception e) {
            try {
                Path copy = brokenCopyPath(file);
                Files.copy(file, copy);
                LOGGER.error("Couldn't read {}; saved it as {} and started with an empty config", file, copy.getFileName(), e);
                return new Loaded(new Data(), true);
            } catch (Exception copyError) {
                LOGGER.error("Couldn't read {} or save a copy of it; starting with an empty config and not saving "
                        + "until the config is loaded again", file, e);
                return new Loaded(new Data(), false);
            }
        }
    }

    /** A free name next to [file]: filtercore.broken-20261110-123100.json, then -2, -3... in the same second. */
    private static Path brokenCopyPath(Path file) {
        String name = file.getFileName().toString();
        String base = name.endsWith(".json") ? name.substring(0, name.length() - 5) : name;
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT));
        Path copy = file.resolveSibling(base + ".broken-" + stamp + ".json");
        for (int n = 2; Files.exists(copy); n++) copy = file.resolveSibling(base + ".broken-" + stamp + "-" + n + ".json");
        return copy;
    }

    /**
     * The settings in [json], with defaults filled in and values put in range; null for an empty file. Members it
     * doesn't read are kept to be written back, and every section added so far reads its own.
     */
    static Data parse(String json) {
        JsonElement root = JsonParser.parseString(json);
        if (root.isJsonNull()) return null;
        if (!root.isJsonObject()) throw new JsonSyntaxException("Not a JSON object: " + root);
        JsonObject object = root.getAsJsonObject();
        Data parsed = GSON.fromJson(object, Data.class);
        Set<String> known = new HashSet<>(DATA_MEMBERS);
        known.addAll(RETIRED_MEMBERS);
        parsed.unknown = JsonMembers.unknown(object, known);
        parsed.sections = new LinkedHashMap<>();
        if (object.get("zones") instanceof JsonArray zones && parsed.zones != null) {
            for (int i = 0; i < zones.size() && i < parsed.zones.size(); i++) {
                Zone zone = parsed.zones.get(i);
                if (zone != null && zones.get(i).isJsonObject()) zone.unknown = JsonMembers.unknown(zones.get(i).getAsJsonObject(), Zone.MEMBERS);
            }
        }
        parsed.normalize();
        for (Section<?> section : sections()) parsed.section(section);
        return parsed;
    }

    /** [data] as saved; kinds with nothing listed are dropped from it first. */
    static String toJson(Data data) {
        data.dropEmptyKinds();
        JsonObject tree = GSON.toJsonTree(data).getAsJsonObject();
        JsonArray zones = tree.getAsJsonArray("zones");
        for (int i = 0; i < data.zones.size(); i++) JsonMembers.addMissing(zones.get(i).getAsJsonObject(), data.zones.get(i).unknown);
        data.sections.forEach((section, claimed) -> section.write(tree, claimed));
        JsonMembers.addMissing(tree, data.unknown);
        return GSON.toJson(JsonMembers.ordered(tree, MEMBER_ORDER_130));
    }

    /**
     * The file a save really replaces. If the config path is a symlink (or a chain of them) that is the final target,
     * so the links stay in place, as they would with a direct write.
     *
     * A dangling link is refused rather than followed: creating whatever it points at could put a file somewhere
     * the user never meant, so such a config is simply not saved. A file that isn't writable is refused too, since a
     * direct write would have failed and replacing it through a writable folder would silently get around that.
     */
    private static Path saveTarget() throws IOException {
        Path path = file.toAbsolutePath();
        Path target;
        try {
            target = path.toRealPath();
        } catch (NoSuchFileException e) {
            if (Files.isSymbolicLink(path)) throw new IOException(path + " is a symbolic link to a missing file", e);
            return path; // first run: the file doesn't exist yet
        }
        if (!Files.isWritable(target)) throw new IOException(target + " is not writable");
        return target;
    }

    private static void save() {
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
        IOException error = tryWrite();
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

    /** Writes the settings to a temporary file and puts it in place of the file; null if that worked. */
    private static IOException tryWrite() {
        Path temp = null; // only set once this save has created its own file
        try {
            Path target = saveTarget();
            // A bare filename has no parent, so saveTarget() works on an absolute path.
            temp = Files.createTempFile(target.getParent(), target.getFileName() + ".", ".tmp");
            try (FileChannel out = FileChannel.open(temp, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                ByteBuffer bytes = ByteBuffer.wrap(toJson(data).getBytes(StandardCharsets.UTF_8));
                while (bytes.hasRemaining()) out.write(bytes);
                out.force(true);
            }
            // The temp file starts out private (0600, owned by us); give it the old file's access rules. Any failure
            // here keeps the previous file, like a failed write.
            if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) copyAccessMetadata(target, temp);
            // No fallback to a non-atomic replace: if the filesystem can't move atomically, the previous file is kept.
            replaceWithRetries(temp, target);
            return null;
        } catch (IOException e) {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                    // leave it; its name is unique, so it never affects later saves
                }
            }
            return e;
        }
    }

    /** Puts [temp] in place of [target], trying again a few times while something holds the file open. */
    private static void replaceWithRetries(Path temp, Path target) throws IOException {
        for (int attempt = 1; ; attempt++) {
            try {
                replacer.replace(temp, target);
                return;
            } catch (AtomicMoveNotSupportedException e) {
                throw e; // trying again won't change the filesystem
            } catch (IOException e) {
                if (attempt >= REPLACE_ATTEMPTS) throw e;
            }
            try {
                Thread.sleep(REPLACE_PAUSE_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException("Interrupted while saving " + target);
            }
        }
    }

    /**
     * Copies who may access [from] onto [to], using the standard NIO attribute views the platform offers: the ACL
     * (if exposed), and on POSIX the group, the owner and the permission bits. Views the platform doesn't offer are
     * skipped. Throws if a supported attribute can't be read or applied, so the caller keeps the previous file.
     *
     * Limits: Java has no portable view for POSIX default/extended ACLs, SELinux labels, other extended attributes,
     * Windows owner/DACL inheritance details beyond what {@link AclFileAttributeView} reports, or macOS/NTFS
     * metadata. Changing the owner normally needs privileges, so a file owned by someone else can't be replaced by an
     * unprivileged user; the save then fails and the old file stays. The owner and group are only set when they differ.
     */
    private static void copyAccessMetadata(Path from, Path to) throws IOException {
        // A view being available isn't enough (the Windows JDK offers the ACL view on volumes without persistent
        // ACLs, e.g. FAT), so the volumes themselves are asked too.
        AclFileAttributeView fromAcl = supportedView(from, AclFileAttributeView.class);
        AclFileAttributeView toAcl = supportedView(to, AclFileAttributeView.class);
        if (fromAcl != null && toAcl != null) toAcl.setAcl(applicableAcl(from, fromAcl.getAcl()));

        PosixFileAttributeView fromPosix = supportedView(from, PosixFileAttributeView.class);
        PosixFileAttributeView toPosix = supportedView(to, PosixFileAttributeView.class);
        if (fromPosix != null && toPosix != null) {
            PosixFileAttributes wanted = fromPosix.readAttributes();
            PosixFileAttributes current = toPosix.readAttributes();
            if (!wanted.group().equals(current.group())) toPosix.setGroup(wanted.group());
            if (!wanted.owner().equals(current.owner())) toPosix.setOwner(wanted.owner());
            // Last, because changing the owner or group can clear setuid/setgid bits.
            toPosix.setPermissions(wanted.permissions());
        }
    }

    /** The view of [path], or null if the file's volume doesn't really support it (or the JDK has no such view). */
    private static <V extends FileAttributeView> V supportedView(Path path, Class<V> type) throws IOException {
        if (!Files.getFileStore(path).supportsFileAttributeView(type)) return null;
        return Files.getFileAttributeView(path, type);
    }

    /**
     * The ACL to apply, or an exception if it can't be applied faithfully. The JDK reads both a missing (null) DACL,
     * which allows everyone, and an empty DACL, which allows no one, as an empty list, so it can't be told which one
     * it is. Applying either could silently widen or lock out access, and substituting the folder's defaults could
     * weaken a restrictive ACL, so the save is refused and the previous file kept.
     */
    static List<AclEntry> applicableAcl(Path from, List<AclEntry> acl) throws IOException {
        if (acl.isEmpty()) {
            throw new IOException("the ACL of " + from + " is empty, which the JDK can't tell apart from no ACL at all,"
                    + " so it can't be copied safely");
        }
        return acl;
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
