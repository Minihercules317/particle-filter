package particlefilter.api;

import java.util.List;
import java.util.function.Function;

/**
 * How one {@link FilterKind}'s entries show in the shared menu: the Hidden page, the zone editor and the Zones page
 * list the entries of every kind added to {@link ModuleRegistries#KINDS}, grouped by kind, with each kind's name
 * above its group once more than one kind is added.
 */
public interface KindMenu {

    FilterKind kind();

    /** Language key of the kind's name, shown above its entries when more than one kind is added: "Particles". */
    String nameKey();

    /** How [entry] reads in a list. */
    String entryName(String entry);

    /** The color of [entry]'s dot in a list. */
    int entryColor(String entry);

    /** The Hidden page's box for typing entries of this kind, or null for none. */
    default AddBox addBox() {
        return null;
    }

    /**
     * The Hidden page's box: [labelKey] names it for narration, [hintKey] is shown while it is empty, [buttons] beside
     * it each hide its text as an entry, and Enter hides what [enter] makes of the text. The first kind with a box gives
     * the label and hint; every kind's buttons are shown, and Enter takes the first kind's entry that isn't null.
     */
    record AddBox(String labelKey, String hintKey, List<AddButton> buttons, Function<String, String> enter) {}

    /** A button beside the box: [entry] turns the box's text into an entry, or null if it isn't valid. */
    record AddButton(String labelKey, String tooltipKey, Function<String, String> entry) {}
}
