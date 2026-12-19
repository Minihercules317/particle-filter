package filtercore.scan;

import filtercore.api.FilterKind;
import filtercore.filter.EntryPattern;
import filtercore.filter.EntryPattern.TagCheck;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Scan results of one kind grouped like folders, so a whole group can be hidden with one switch. For particles, whose
 * keys may name the block they were made from after "@" (the kind's source part):
 *
 * <pre>
 * Minecraft                      minecraft:* and *@minecraft:*
 *   smoke                        minecraft:smoke
 *   block                        minecraft:block (made from blocks of several mods)
 *     GeOre blocks               minecraft:block@geore:*
 *       ruby_ore                 minecraft:block@geore:ruby_ore
 *     Minecraft blocks           minecraft:block@minecraft:*
 *   Made from Minecraft blocks   *@minecraft:*
 * GeOre                          geore:* and *@geore:*
 *   Made from GeOre blocks       *@geore:* (the same particles as under "block" above, listed again)
 * Other                          keys that are class names; no switch of its own
 * </pre>
 *
 * Each mod is a folder for its own keys and, for a kind with a source part, everything from its sources. Folders with
 * only one folder in them take that folder's contents (except Other, which has no switch of its own), and below the
 * top level a folder with only one key in it is replaced by it. A kind without a source part gets a folder per mod
 * holding its keys. When the results list more than one kind, each kind's folders go under a heading
 * ({@link #heading}).
 */
public final class ResultTree {

    /**
     * One thing a scan saw, by key, with how often, its [weight] in the order (a particle's count, a type's render
     * time) and whether the rules hid every one.
     */
    public record Item(String key, int count, double weight, boolean allHidden) {
        /** An item weighing its count. */
        public Item(String key, int count, boolean allHidden) {
            this(key, count, count, allHidden);
        }
    }

    public enum Role {
        /** A kind's results, when more than one kind is listed. */
        KIND,
        /** A mod: its keys, and everything from its sources. */
        MOD,
        /** Everything from one mod's sources, inside that mod's folder. */
        MOD_SOURCES,
        /** One id from several sources. */
        ID,
        /** One id from one mod's sources, inside its id's folder. */
        SOURCE_MOD,
        /** Keys that are class names; nothing hides them all, so it has no switch. */
        OTHER,
        /** One key as a scan saw it. */
        LEAF
    }

    public static final class Node {
        /** Unique among the tree's nodes, the same for the same folder in every scan; for remembering what is open. */
        public final String id;
        /** The kind of the keys and rules in it. */
        public final FilterKind kind;
        public final Role role;
        /** The mod of a MOD, MOD_SOURCES or SOURCE_MOD folder, the id of an ID folder, the key of a LEAF, the kind's id. */
        public final String name;
        /** The entries that hide exactly this group; empty for OTHER. */
        public final List<String> rules;
        public final List<Node> children;
        /** The keys of everything in this group. */
        public final List<String> leaves;
        public final int count;
        public final double weight;
        public final boolean allHidden;

        private Node(String id, FilterKind kind, Role role, String name, List<String> rules, List<Node> children, List<String> leaves,
                     int count, double weight, boolean allHidden) {
            this.id = id;
            this.kind = kind;
            this.role = role;
            this.name = name;
            this.rules = rules;
            this.children = children;
            this.leaves = leaves;
            this.count = count;
            this.weight = weight;
            this.allHidden = allHidden;
        }

        public boolean isFolder() {
            return role != Role.LEAF;
        }

        @Override
        public String toString() {
            return role + " " + name + (children.isEmpty() ? "" : " " + children);
        }
    }

    /** Folder name of keys that are class names. */
    public static final String OTHER = "other";

    private ResultTree() {}

    /** The top-level folders for [items] of [kind]: one per mod, then Other. */
    public static List<Node> build(FilterKind kind, List<Item> items) {
        Map<String, List<Item>> byIdMod = new TreeMap<>();
        Map<String, List<Item>> bySourceMod = new TreeMap<>();
        List<Item> classNamed = new ArrayList<>();
        for (Item item : items) {
            String id = EntryPattern.idOf(item.key);
            String source = EntryPattern.sourceOf(item.key);
            if (id.contains(":")) byIdMod.computeIfAbsent(namespace(id), k -> new ArrayList<>()).add(item);
            else classNamed.add(item);
            if (source != null) bySourceMod.computeIfAbsent(namespace(source), k -> new ArrayList<>()).add(item);
        }
        Set<String> mods = new LinkedHashSet<>(byIdMod.keySet());
        mods.addAll(bySourceMod.keySet());

        String root = kind.id() + "/";
        List<Node> top = new ArrayList<>();
        for (String mod : mods) {
            String id = root + "mod:" + mod;
            List<Node> children = new ArrayList<>(ids(kind, id, byIdMod.getOrDefault(mod, List.of())));
            List<Item> fromSources = bySourceMod.getOrDefault(mod, List.of());
            List<String> rules = new ArrayList<>(List.of(mod + ":*"));
            if (!fromSources.isEmpty()) {
                String sourcesId = id + "/sources";
                children.add(folder(sourcesId, kind, Role.MOD_SOURCES, mod, List.of(anyFromModSources(mod)), leaves(kind, sourcesId, fromSources)));
            }
            if (kind.sourcePart()) rules.add(anyFromModSources(mod));
            top.add(simplify(folder(id, kind, Role.MOD, mod, rules, children), true));
        }
        if (!classNamed.isEmpty()) top.add(simplify(folder(root + OTHER, kind, Role.OTHER, OTHER, List.of(), ids(kind, root + OTHER, classNamed)), true));
        top.sort(ORDER);
        return top;
    }

    /** A heading for [kind]'s results [children] when more than one kind is listed; [rules] for its switch, or none. */
    public static Node heading(FilterKind kind, List<String> rules, List<Node> children) {
        return folder(kind.id(), kind, Role.KIND, kind.id(), rules, children);
    }

    /** The folders of ids in [items] (all of one mod, or all class names) under [parentId]. */
    private static List<Node> ids(FilterKind kind, String parentId, List<Item> items) {
        Map<String, List<Item>> byId = new LinkedHashMap<>();
        for (Item item : items) byId.computeIfAbsent(EntryPattern.idOf(item.key), k -> new ArrayList<>()).add(item);
        List<Node> nodes = new ArrayList<>();
        byId.forEach((base, group) -> {
            if (group.size() == 1 && EntryPattern.sourceOf(group.get(0).key) == null) {
                nodes.add(leaf(kind, parentId, group.get(0)));
                return;
            }
            String id = parentId + "/id:" + base;
            Map<String, List<Item>> bySourceMod = new TreeMap<>();
            List<Node> children = new ArrayList<>();
            for (Item item : group) {
                String source = EntryPattern.sourceOf(item.key);
                if (source == null) children.add(leaf(kind, id, item));
                else bySourceMod.computeIfAbsent(namespace(source), k -> new ArrayList<>()).add(item);
            }
            bySourceMod.forEach((mod, fromMod) -> {
                String modId = id + "/sources:" + mod;
                children.add(folder(modId, kind, Role.SOURCE_MOD, mod, List.of(base + EntryPattern.SOURCE + mod + ":*"), leaves(kind, modId, fromMod)));
            });
            nodes.add(folder(id, kind, Role.ID, base, List.of(base), children));
        });
        return nodes;
    }

    private static List<Node> leaves(FilterKind kind, String parentId, List<Item> items) {
        return items.stream().map(item -> leaf(kind, parentId, item)).toList();
    }

    private static Node leaf(FilterKind kind, String parentId, Item item) {
        return new Node(parentId + "/" + item.key, kind, Role.LEAF, item.key, List.of(item.key), List.of(), List.of(item.key), item.count,
            item.weight, item.allHidden);
    }

    private static Node folder(String id, FilterKind kind, Role role, String name, List<String> rules, List<Node> children) {
        List<Node> sorted = new ArrayList<>(children);
        sorted.sort(ORDER);
        Set<String> leaves = new LinkedHashSet<>();
        int count = 0;
        double weight = 0;
        boolean allHidden = true;
        for (Node child : sorted) {
            leaves.addAll(child.leaves);
            count += child.count;
            weight += child.weight;
            allHidden &= child.allHidden;
        }
        // A key listed twice (under its id and under the mod of its source) counts once.
        if (leaves.size() < sorted.stream().mapToInt(c -> c.leaves.size()).sum()) {
            Map<String, Node> once = new LinkedHashMap<>();
            for (Node child : sorted) collectLeaves(child, once);
            count = once.values().stream().mapToInt(n -> n.count).sum();
            weight = once.values().stream().mapToDouble(n -> n.weight).sum();
        }
        return new Node(id, kind, role, name, List.copyOf(rules), List.copyOf(sorted), List.copyOf(leaves), count, weight, allHidden);
    }

    private static void collectLeaves(Node node, Map<String, Node> leaves) {
        if (node.role == Role.LEAF) leaves.put(node.name, node);
        else node.children.forEach(c -> collectLeaves(c, leaves));
    }

    /**
     * Shortens [node]'s branches: a folder with rules holding only one folder takes that folder's contents (keeping its
     * own rules, which cover them; Other has none, so it keeps the folder and its switch), and below the top level a
     * folder holding only one key is replaced by it.
     */
    private static Node simplify(Node node, boolean top) {
        if (!node.isFolder()) return node;
        List<Node> children = node.children.stream().map(c -> simplify(c, false)).toList();
        while (!node.rules.isEmpty() && children.size() == 1 && children.get(0).isFolder()) children = children.get(0).children;
        if (!top && children.size() == 1) return children.get(0);
        return folder(node.id, node.kind, node.role, node.name, node.rules, children);
    }

    /** Groups still showing first, then the heaviest, then by name. */
    private static final Comparator<Node> ORDER = Comparator.comparing((Node n) -> n.allHidden)
        .thenComparing(Comparator.comparingDouble((Node n) -> n.weight).reversed())
        .thenComparing(n -> n.name);

    private static String namespace(String id) {
        int colon = id.indexOf(':');
        return colon < 0 ? id : id.substring(0, colon);
    }

    private static String anyFromModSources(String mod) {
        return EntryPattern.ANY + EntryPattern.SOURCE + mod + ":*";
    }

    // ---------------------------------------------------------------- Switch states

    public enum State { OFF, PARTIAL, ON }

    /**
     * How a node's switch shows, for one column. [state]: whether every key in it is hidden, some, or none. [locked]:
     * switching it off wouldn't show any of them, because entries outside the group hide every one ([lockedBy]), such
     * as a switched-on mod folder above it. Entries outside the group that hide only some of its keys are in [lockedBy]
     * too. [asGroup]: every key is hidden by one of the node's own rules, so it was switched on as a whole and the
     * folders inside it are locked ({@link #inside}).
     */
    public record Coverage(State state, boolean locked, List<String> lockedBy, boolean asGroup) {}

    /**
     * [own], the coverage of a node inside [parent] whose coverage is [above]: locked as well while the parent is
     * locked or switched on as a group. Otherwise switching the node off could delete one of the parent's own rules
     * (a mod's "Made from … blocks" folder shares "*@mod:*" with it) and leave the parent partly on.
     */
    public static Coverage inside(Coverage own, Node parent, Coverage above) {
        if (above.locked) return new Coverage(own.state, true, above.lockedBy, own.asGroup);
        if (above.asGroup) return new Coverage(own.state, true, parent.rules, own.asGroup);
        return own;
    }

    /** What a column's rules do to each key, for {@link #coverage}. */
    public interface Hiding {
        /** The switched-on entries that apply to the key [key] somewhere. */
        Collection<String> entries(String key);

        /** True if the entries [which] accepts are enough to hide [key] at every spot the column's switch would cover. */
        boolean everySpot(String key, Predicate<String> which);
    }

    /** [node]'s switch for a column whose entries apply wherever a key is seen: [entriesFor] lists those for each. */
    public static Coverage coverage(Node node, Function<String, ? extends Collection<String>> entriesFor, TagCheck tags) {
        return coverage(node, new Hiding() {
            @Override
            public Collection<String> entries(String key) {
                return entriesFor.apply(key);
            }

            @Override
            public boolean everySpot(String key, Predicate<String> which) {
                return entriesFor.apply(key).stream().anyMatch(e -> which.test(e) && EntryPattern.entryMatches(node.kind, e, key, tags));
            }
        }, tags);
    }

    /**
     * [node]'s switch for a column that hides keys as [hiding] says. A key hidden at some of its spots only makes the
     * switch partly on, and entries outside the group lock it only if they hide all of it at every spot.
     */
    public static Coverage coverage(Node node, Hiding hiding, TagCheck tags) {
        int touched = 0;
        int covered = 0;
        int coveredOutside = 0;
        int coveredByRules = 0;
        Set<String> lockedBy = new LinkedHashSet<>();
        for (String leaf : node.leaves) {
            boolean hidden = false;
            boolean outside = false;
            boolean byRule = false;
            for (String entry : hiding.entries(leaf)) {
                if (!EntryPattern.entryMatches(node.kind, entry, leaf, tags)) continue;
                hidden = true;
                byRule |= node.rules.contains(entry);
                if (!owns(node, entry, tags)) {
                    outside = true;
                    lockedBy.add(entry);
                }
            }
            if (!hidden) continue;
            touched++;
            if (hiding.everySpot(leaf, e -> true)) covered++;
            if (outside && hiding.everySpot(leaf, e -> !owns(node, e, tags))) coveredOutside++;
            if (byRule && hiding.everySpot(leaf, node.rules::contains)) coveredByRules++;
        }
        State state = touched == 0 ? State.OFF : covered == node.leaves.size() ? State.ON : State.PARTIAL;
        return new Coverage(state, coveredOutside > 0 && coveredOutside == node.leaves.size(), List.copyOf(lockedBy),
            !node.leaves.isEmpty() && coveredByRules == node.leaves.size());
    }

    /** True if [entry] is one of [node]'s rules or covered by one, so switching the node off removes it. */
    public static boolean owns(Node node, String entry, TagCheck tags) {
        for (String rule : node.rules) if (EntryPattern.covers(node.kind, rule, entry, tags)) return true;
        return false;
    }
}
