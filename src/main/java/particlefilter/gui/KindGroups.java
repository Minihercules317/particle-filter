package particlefilter.gui;

import particlefilter.api.FilterKind;
import particlefilter.api.KindMenu;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/** A list's entries grouped by kind, as the Hidden page and the zone editor show them. */
public final class KindGroups {

    /** One kind's entries: switched-on ones first, then switched-off ones, each in the order they were added. */
    public record Group(KindMenu menu, List<String> entries) {}

    private KindGroups() {}

    /** The groups of [kinds] that have entries, in the kinds' order; [on] and [off] give each kind's lists. */
    public static List<Group> of(List<KindMenu> kinds, Function<FilterKind, List<String>> on, Function<FilterKind, List<String>> off) {
        List<Group> groups = new ArrayList<>();
        for (KindMenu menu : kinds) {
            Set<String> listed = new LinkedHashSet<>(on.apply(menu.kind()));
            listed.addAll(off.apply(menu.kind()));
            if (!listed.isEmpty()) groups.add(new Group(menu, List.copyOf(listed)));
        }
        return groups;
    }

    /** Each group's kind is named above it only when more than one kind is added. */
    public static boolean showNames(List<KindMenu> kinds) {
        return kinds.size() > 1;
    }

    /** How many entries the groups list. */
    public static int count(List<Group> groups) {
        return groups.stream().mapToInt(g -> g.entries().size()).sum();
    }

    /** How many entries of [kinds] are switched on, [on] giving each kind's. */
    public static int onCount(List<KindMenu> kinds, Function<FilterKind, List<String>> on) {
        return kinds.stream().mapToInt(k -> on.apply(k.kind()).size()).sum();
    }
}
