package filtercore.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * A module's own settings in the config file ({@link #of}): an object under [id], or with [flat] its members at the top
 * level (the scan's settings, where Particle Filter 1.3.0 reads them). Read the first time they are asked for after a
 * load, from the members nothing else read, so a module may add its section before or after the file is loaded. A
 * section no installed module adds is kept as it was.
 */
public final class ConfigSection<T extends ConfigSection.Values> {

    /** A module's settings, read from and written to the file by Gson. Fields left out of the file keep their defaults. */
    public interface Values {
        /** Fills defaults for fields missing from older or hand-edited files and puts values back in range. */
        default void normalize() {}
    }

    /** A section's settings as read, and the members of its object it didn't read. */
    record Claimed(Values values, JsonObject unknown) {}

    private static final Logger LOGGER = LoggerFactory.getLogger("Filter Core");
    private static final Pattern ID = Pattern.compile("[a-z0-9_]+");
    private static final Map<String, ConfigSection<?>> SECTIONS = new LinkedHashMap<>();

    /**
     * The section [id] with settings of [type], added the first time; asking again gives the same one. Throws if the id
     * or, for a flat section, a member is already taken by the config or another section.
     */
    public static synchronized <T extends Values> ConfigSection<T> of(String id, Class<T> type, boolean flat) {
        ConfigSection<?> existing = SECTIONS.get(id);
        if (existing != null) {
            if (existing.type != type || existing.flat != flat) throw new IllegalArgumentException("Two sections with the id " + id);
            @SuppressWarnings("unchecked") ConfigSection<T> same = (ConfigSection<T>) existing;
            return same;
        }
        if (!ID.matcher(id).matches()) throw new IllegalArgumentException("Not a valid section id: " + id);
        Set<String> taken = new HashSet<>(ConfigFile.READ_MEMBERS);
        for (ConfigSection<?> other : SECTIONS.values()) {
            if (other.flat) taken.addAll(other.members);
            else taken.add(other.id);
        }
        ConfigSection<T> section = new ConfigSection<>(id, type, flat);
        for (String name : flat ? section.members : Set.of(id)) {
            if (taken.contains(name)) throw new IllegalArgumentException("The member " + name + " of " + section + " is taken");
        }
        SECTIONS.put(id, section);
        return section;
    }

    /** Takes [section] out again, for tests: sections a module adds stay for the whole game. */
    static synchronized void remove(ConfigSection<?> section) {
        SECTIONS.remove(section.id, section);
    }

    static synchronized List<ConfigSection<?>> all() {
        return List.copyOf(SECTIONS.values());
    }

    final String id;
    final Class<T> type;
    final boolean flat;
    final Set<String> members;

    private ConfigSection(String id, Class<T> type, boolean flat) {
        this.id = id;
        this.type = type;
        this.flat = flat;
        this.members = Set.copyOf(JsonMembers.of(type));
    }

    /** The settings as loaded; change their fields, then call {@link #save}. */
    public T get() {
        return CoreConfig.data().section(this);
    }

    /** Writes the settings, or waits while saves are held ({@link CoreConfig#batch}, {@link CoreConfig#unsaved}). Not a rule change. */
    public void save() {
        CoreConfig.save();
    }

    /** Takes this section's members out of [unknown] and reads them; defaults where they can't be read. */
    Claimed claim(JsonObject unknown) {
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
            values = ConfigFile.GSON.fromJson(source, type);
        } catch (RuntimeException e) {
            LOGGER.warn("Couldn't read the {} settings; using their defaults", id, e);
            values = ConfigFile.GSON.fromJson(new JsonObject(), type);
        }
        values.normalize();
        return new Claimed(values, flat ? null : JsonMembers.unknown(source, members));
    }

    /** Adds the settings to the file's [tree], with the members of its own object it didn't read. */
    void write(JsonObject tree, Claimed claimed) {
        JsonObject values = ConfigFile.GSON.toJsonTree(claimed.values()).getAsJsonObject();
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
