package filtercore.world;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The world and dimension the player is in, which zones are kept under: the server's address (a LAN world's name,
 * {@link #setServer}), or the save's folder name in singleplayer, and the dimension id. Both are null outside a world.
 * {@link GameWorld} reads them from the game every tick; this class only holds them and tells listeners when they
 * change, so it works without the game.
 */
public final class WorldKey {

    /**
     * One change of world or dimension. [legacyKey] is the key this world's zones had in earlier versions, if they
     * should move to [world] ({@link #legacyKey}, or a LAN world's address); null otherwise, and always null when only
     * the dimension changed.
     */
    public record Change(String oldWorld, String oldDimension, String world, String dimension, String legacyKey) {
        public boolean worldChanged() {
            return !Objects.equals(oldWorld, world);
        }

        public boolean dimensionChanged() {
            return !Objects.equals(oldDimension, dimension);
        }
    }

    private static volatile String world;
    private static volatile String dimension;
    private static final List<Consumer<Change>> listeners = new CopyOnWriteArrayList<>();

    private WorldKey() {}

    /** Server address or LAN world's name, or the save's folder name in singleplayer. Null when not in a world. */
    public static String world() {
        return world;
    }

    public static String dimension() {
        return dimension;
    }

    public static boolean inWorld() {
        return world != null;
    }

    /**
     * Calls [listener] after every change, in the order listeners were added. Returns what removes it again.
     */
    public static Runnable onChange(Consumer<Change> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    /** {@link #set(String, String, Supplier)} for a world with no key from earlier versions. */
    public static Change set(String newWorld, String newDimension) {
        return set(newWorld, newDimension, () -> null);
    }

    /**
     * Makes [newWorld] and [newDimension] current and tells the listeners. Returns the change, or null if both were
     * already current. [legacyKey] gives the world's key from earlier versions ({@link Change}); it may look at the
     * disk, and this runs every tick, so it is asked only when the world changes.
     */
    public static Change set(String newWorld, String newDimension, Supplier<String> legacyKey) {
        if (Objects.equals(newWorld, world) && Objects.equals(newDimension, dimension)) return null;
        String legacy = Objects.equals(newWorld, world) ? null : legacyKey.get();
        Change change = new Change(world, dimension, newWorld, newDimension, legacy);
        world = newWorld;
        dimension = newDimension;
        for (Consumer<Change> listener : listeners) listener.accept(change);
        return change;
    }

    /**
     * {@link #set(String, String, Supplier)} for a server: its key is its [address], or for a [lan] world its [name],
     * which the game makes of the host's name and the world's. A LAN world gets another port each time it is opened, so
     * its address, its key up to 1.0.0, doesn't last.
     */
    public static Change setServer(String address, String name, boolean lan, String newDimension) {
        return lan ? set("LAN: " + name, newDimension, () -> address) : set(address, newDimension);
    }

    /**
     * Before 1.3.0 singleplayer zones were kept under the world's name, [name], not its save [folder]. That name, so
     * its zones move to the folder, unless it is the folder's own name or another save's folder has that name (its
     * zones may be that save's). Null if nothing should move.
     */
    public static String legacyKey(Path folder, String name) {
        if (name == null || name.equals(folder.getFileName().toString())) return null;
        try {
            Path parent = folder.getParent();
            if (parent != null && Files.isDirectory(parent.resolve(name))) return null;
        } catch (InvalidPathException e) {
            // A name no folder could have: no other save can own its zones.
        }
        return name;
    }
}
