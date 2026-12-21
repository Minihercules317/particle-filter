package filtercore.config;

import com.google.gson.JsonObject;
import filtercore.api.EntryPattern;
import filtercore.api.FilterKind;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * The saved settings, as stored in the file: what {@link ConfigFile} reads and writes and {@link CoreConfig} keeps.
 * Fields are named as in the file, and older versions read the same names, so they never change.
 */
final class ConfigData {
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
    CoreConfig.Window window;
    /** Added after 1.3.0: Everywhere entries of every kind but particles, by kind id; null while none has any. */
    Map<String, Entries> everywhere;
    /** Members of the file this version doesn't read, written back as they were. */
    transient JsonObject unknown;
    /** Each section's settings, once read from the file; written back after the members above. */
    transient Map<ConfigSection<?>, ConfigSection.Claimed> sections = new LinkedHashMap<>();

    /** [section]'s settings, read from the members nothing else read the first time it is asked for. */
    <T extends ConfigSection.Values> T section(ConfigSection<T> section) {
        ConfigSection.Claimed claimed = sections.get(section);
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
