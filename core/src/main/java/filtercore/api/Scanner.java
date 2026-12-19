package filtercore.api;

import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * One kind's part of the Scan page ({@link ModuleRegistries#SCANNERS}): what it records while a scan runs, and how its
 * results read. The core runs the scan (its length, radius and target), groups each kind's results into folders
 * (by mod, then key) and gives them Everywhere and Here switches.
 *
 * Texts: the page's own texts (status line, empty states, column labels, the Here line, Zone options) are the
 * scanner's {@link #key}s while it is the only one added, so a module alone reads as before; with several, the core's
 * {@code filtercore.scan.*} texts. A row's texts (tooltips, notices) are always its kind's scanner's.
 */
public interface Scanner {

    FilterKind kind();

    /** Starts recording what is within [radius] blocks of [at]. A scan already running was stopped first. */
    void start(Vec3 at, int radius);

    /** Stops recording and returns what it saw, one result per key. */
    List<ScanResult> finish();

    /** Stops recording without results, e.g. on leaving the world. */
    void stop();

    /** The language key of the text [name] ("status_idle", "group.tooltip"...) for this kind. */
    String key(String name);

    /** How a key reads in the results: "minecraft:smoke", "Water Wheel". */
    String name(String key);

    /** How a source (the part after "@") reads in the results, for kinds that have one: a block's name. */
    default String sourceName(String source) {
        return source;
    }

    /** How a rule entry reads, in tooltips listing what a folder's switches hide. */
    String entryName(String entry);

    /** The color of a result's dot. */
    int color(String key);

    /**
     * What a row shows beside its name, "×12" or "0.42 ms", from what its results add up to: [count] seen and their
     * [weight] ({@link ScanResult#weight}).
     */
    String measure(int count, double weight);

    /** The tooltip of a result's row: what it is, how often it was seen, where, and what hid it. */
    Component tooltip(ScanResult result);

    /**
     * The entries the kind's heading switches add when the results list more than one kind, such as "*" for every
     * block entity; empty for no switch. Such a heading has no Everywhere switch.
     */
    default List<String> headingRules() {
        return List.of();
    }

    /**
     * The ways this kind's rows may apply their rules, each adding entries to a kind of its own, the first for a row no
     * rule covers yet; one of them may be {@link #kind} itself. Empty: rules are entries of {@link #kind} and rows have
     * no mode button. Each row with switches shows a button cycling through them, which moves the entries the row's
     * switches added to the next mode's kind ({@code Scan.cycleMode}).
     */
    default List<RuleMode> modes() {
        return List.of();
    }
}
