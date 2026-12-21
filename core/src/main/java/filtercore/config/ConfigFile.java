package filtercore.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Reading and writing the config file: its JSON format (members this version doesn't read are kept, and 1.3.0's order
 * of members), a file that can't be read (copied aside first), and safe saves (a temporary file put in place of the
 * old one in one step, with the old one's access rules, tried again while another program holds the file open).
 *
 * Holds no settings: {@link CoreConfig} keeps them and decides when to save; {@link ConfigData} is the file's shape.
 */
final class ConfigFile {

    /** The core's log name; a logger of its own so the config code runs without the game (unit tests). */
    private static final Logger LOGGER = LoggerFactory.getLogger("Filter Core");
    static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    /** The members {@link ConfigData} reads and writes. */
    private static final Set<String> DATA_MEMBERS = JsonMembers.of(ConfigData.class);
    /** Members older versions wrote that are read no more, and dropped: a Diagnostic page's scan length (1.3.0 builds). */
    private static final Set<String> RETIRED_MEMBERS = Set.of("diagnosticSeconds");
    /**
     * The order 1.3.0 wrote its members in, kept so a file looks as it did; members it didn't have follow. The scan
     * settings, now the scan's own section ({@code ScanSettings}), are among them.
     */
    private static final List<String> MEMBER_ORDER_130 = List.of("hiddenParticles", "zones", "mode", "disabledParticles",
        "scanSeconds", "sourceDistance", "mergePercent", "scanRadius", "maxZones", "zoneOptionsOpen", "walkInMenu",
        "zoneTracers", "window");
    /** The top-level members read by this version or dropped as retired: a section may take none of them. */
    static final Set<String> READ_MEMBERS = union(DATA_MEMBERS, RETIRED_MEMBERS);

    /**
     * How many times a save tries to replace the file before giving up for now. On Windows a virus scanner, search
     * indexer or sync client can hold the file open for a moment, and replacing it fails meanwhile; Minecraft's own
     * saves retry for the same reason ({@code Util.safeReplaceFile}).
     */
    static final int REPLACE_ATTEMPTS = 5;
    private static final long REPLACE_PAUSE_MS = 20;

    /** Puts the finished temporary file in place of the config file. Tests swap it for one that fails on purpose. */
    interface Replacer {
        void replace(Path temp, Path target) throws IOException;
    }

    static Replacer replacer = (temp, target) -> Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE);

    private ConfigFile() {}

    private static Set<String> union(Set<String> a, Set<String> b) {
        Set<String> all = new HashSet<>(a);
        all.addAll(b);
        return Set.copyOf(all);
    }

    /** What [read] found: the settings, and whether the file may be overwritten by later saves. */
    record Loaded(ConfigData data, boolean safeToSave) {}

    /**
     * The settings in [file], or the defaults if it is missing or empty. Saving replaces the file, so one that can't
     * be read (a typo from editing it by hand, say) is first copied next to it as <name>.broken-<time>.json. [file]
     * itself is never changed here.
     * If that copy fails too, the defaults are used but the result is marked unsafe to save.
     * Only a file known not to exist counts as missing; if its existence can't be determined it is treated as present.
     */
    static Loaded read(Path file) {
        if (Files.notExists(file)) return new Loaded(new ConfigData(), true);
        try {
            ConfigData loaded = parse(Files.readString(file));
            return new Loaded(loaded != null ? loaded : new ConfigData(), true);
        } catch (Exception e) {
            try {
                Path copy = brokenCopyPath(file);
                Files.copy(file, copy);
                LOGGER.error("Couldn't read {}; saved it as {} and started with an empty config", file, copy.getFileName(), e);
                return new Loaded(new ConfigData(), true);
            } catch (Exception copyError) {
                LOGGER.error("Couldn't read {} or save a copy of it; starting with an empty config and not saving "
                        + "until the config is loaded again", file, e);
                return new Loaded(new ConfigData(), false);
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
    static ConfigData parse(String json) {
        JsonElement root = JsonParser.parseString(json);
        if (root.isJsonNull()) return null;
        if (!root.isJsonObject()) throw new JsonSyntaxException("Not a JSON object: " + root);
        JsonObject object = root.getAsJsonObject();
        ConfigData parsed = GSON.fromJson(object, ConfigData.class);
        parsed.unknown = JsonMembers.unknown(object, READ_MEMBERS);
        parsed.sections = new LinkedHashMap<>();
        if (object.get("zones") instanceof JsonArray zones && parsed.zones != null) {
            for (int i = 0; i < zones.size() && i < parsed.zones.size(); i++) {
                Zone zone = parsed.zones.get(i);
                if (zone != null && zones.get(i).isJsonObject()) zone.unknown = JsonMembers.unknown(zones.get(i).getAsJsonObject(), Zone.MEMBERS);
            }
        }
        parsed.normalize();
        for (ConfigSection<?> section : ConfigSection.all()) parsed.section(section);
        return parsed;
    }

    /** [data] as saved; kinds with nothing listed are dropped from it first. */
    static String toJson(ConfigData data) {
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
    private static Path saveTarget(Path file) throws IOException {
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

    /**
     * Writes [data] to a temporary file next to [file] and puts it in place of [file]; null if that worked, else the
     * error, with [file] as it was.
     */
    static IOException write(Path file, ConfigData data) {
        Path temp = null; // only set once this save has created its own file
        try {
            Path target = saveTarget(file);
            // A bare filename has no parent, so saveTarget works on an absolute path.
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
}
