package particlefilter.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The members of saved JSON objects: which ones a class reads, and keeping the rest. */
final class JsonMembers {

    private JsonMembers() {}

    /** The members Gson reads into and writes from [type]: its fields, other than static and transient ones. */
    static Set<String> of(Class<?> type) {
        Set<String> names = new LinkedHashSet<>();
        for (Field field : type.getDeclaredFields()) {
            int modifiers = field.getModifiers();
            if (Modifier.isStatic(modifiers) || Modifier.isTransient(modifiers) || field.isSynthetic()) continue;
            names.add(field.getName());
        }
        return names;
    }

    /** The members of [object] not in [known], or null if there are none. */
    static JsonObject unknown(JsonObject object, Set<String> known) {
        JsonObject rest = new JsonObject();
        for (Map.Entry<String, JsonElement> member : object.entrySet()) {
            if (!known.contains(member.getKey())) rest.add(member.getKey(), member.getValue());
        }
        return rest.size() == 0 ? null : rest;
    }

    /** Adds to [into] each member of [from] (may be null) that [into] doesn't have. */
    static void addMissing(JsonObject into, JsonObject from) {
        if (from == null) return;
        for (Map.Entry<String, JsonElement> member : from.entrySet()) {
            if (!into.has(member.getKey())) into.add(member.getKey(), member.getValue());
        }
    }

    /** [object] with the members named in [first] first, in that order, then the rest as they were. */
    static JsonObject ordered(JsonObject object, List<String> first) {
        JsonObject result = new JsonObject();
        for (String name : first) if (object.has(name)) result.add(name, object.get(name));
        for (Map.Entry<String, JsonElement> member : object.entrySet()) {
            if (!result.has(member.getKey())) result.add(member.getKey(), member.getValue());
        }
        return result;
    }
}
