package filtercore.gui.page;

import filtercore.api.EntryPattern;
import filtercore.api.FilterKind;
import filtercore.api.KindMenu;
import filtercore.api.ModuleRegistries;
import filtercore.api.RuleMode;
import filtercore.api.ScanResult;
import filtercore.api.Scanner;
import filtercore.config.Zone;
import filtercore.gui.ModNames;
import filtercore.scan.ResultTree;
import filtercore.scan.Scan;
import filtercore.scan.ScanSettings;
import filtercore.scan.ZoneFit;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * The Scan page's texts and tooltips. The page's own texts are the only scanner's while there is one, so a module alone
 * reads as before, and the core's ({@code filtercore.scan.*}) with several ({@link #text}); a row's are its kind's
 * scanner's ({@link #rowKey}).
 */
final class ScanTexts {

    private ScanTexts() {}

    /**
     * The language key of the page's own text [name]: the only scanner's while there is one, so a module alone reads as
     * before, else the core's.
     */
    static String text(String name) {
        List<Scanner> scanners = Scan.scanners();
        return scanners.size() == 1 ? scanners.get(0).key(name) : "filtercore.scan." + name;
    }

    /** The language key of a row's text [name], from the scanner of its [kind]. */
    static String rowKey(FilterKind kind, String name) {
        Scanner scanner = Scan.scanner(kind);
        return scanner != null ? scanner.key(name) : "filtercore.scan." + name;
    }

    /** The scanner of [node]'s kind. */
    static Scanner scannerOf(ResultTree.Node node) {
        return Scan.scanner(node.kind);
    }

    /** The line under the page's title: what the scan is doing, or what it found. */
    static Component status() {
        List<ScanResult> results = Scan.results();
        if (Scan.isRunning()) {
            return Component.translatable(text("status_running"), Scan.targetName(), Scan.radius());
        } else if (Scan.target() != null) {
            int found = results.size();
            long hidden = results.stream().filter(ScanResult::allHidden).count();
            if (hidden > 0) {
                return Component.translatable(found == 1 ? text("status_done_hidden_one") : text("status_done_hidden"),
                    found, Scan.targetName(), hidden);
            }
            return Component.translatable(found == 1 ? text("status_done_one") : text("status_done"), found, Scan.targetName());
        }
        return Component.translatable(text("status_idle"));
    }

    /** The Scan button's label: Scan, or the seconds left while a scan runs. */
    static Component scanButtonLabel() {
        return Scan.isRunning()
            ? Component.translatable(text("running"), Scan.secondsLeft())
            : Component.translatable(text("button"));
    }

    /** The Scan button's tooltip: the radius and length a scan uses. */
    static Component scanTooltip() {
        return Component.translatable(text("button.tooltip"), ScanSettings.scanRadius(), ScanSettings.scanSeconds());
    }

    /** The radius slider's value: "6 blocks". */
    static Component radiusText(int blocks) {
        return Component.translatable(blocks == 1 ? text("radius_value_one") : text("radius_value"), blocks);
    }

    /** The merge slider's value: "50%". */
    static String percentText(int percent) {
        return percent + "%";
    }

    /**
     * How a row reads: a kind's name, a mod's name, "Made from GeOre blocks", a key, or inside an id's folder its
     * source.
     */
    static String label(ResultTree.Node node, ResultTree.Role parent) {
        Scanner scanner = scannerOf(node);
        return switch (node.role) {
            case KIND -> Component.translatable(kindNameKey(node.kind)).getString();
            case MOD -> ModNames.of(node.name);
            case MOD_SOURCES -> Component.translatable(rowKey(node.kind, "group.made_from"), ModNames.of(node.name)).getString();
            case SOURCE_MOD -> Component.translatable(rowKey(node.kind, "group.mod_blocks"), ModNames.of(node.name)).getString();
            case OTHER -> Component.translatable(rowKey(node.kind, "group.other")).getString();
            case ID -> scanner.name(node.name);
            case LEAF -> {
                String source = EntryPattern.sourceOf(node.name);
                boolean underId = parent == ResultTree.Role.ID || parent == ResultTree.Role.SOURCE_MOD;
                yield source != null && underId ? scanner.sourceName(source) : scanner.name(node.name);
            }
        };
    }

    /** The language key of [kind]'s name in the menu ({@link KindMenu#nameKey}), or its id if no menu is added. */
    private static String kindNameKey(FilterKind kind) {
        for (KindMenu menu : ModuleRegistries.KINDS.all()) if (menu.kind().equals(kind)) return menu.nameKey();
        return kind.id();
    }

    /** What a folder holds and what its switches hide. */
    static Component folderTooltip(ResultTree.Node node, ResultTree.Role parent) {
        if (node.role == ResultTree.Role.OTHER) return Component.translatable(rowKey(node.kind, "group_other.tooltip"), node.leaves.size(), node.count);
        if (node.role == ResultTree.Role.KIND) {
            return Component.translatable(rowKey(node.kind, "heading.tooltip"), label(node, parent), node.leaves.size(), node.count, rulesText(node));
        }
        return Component.translatable(rowKey(node.kind, "group.tooltip"), label(node, parent), node.leaves.size(), node.count, rulesText(node));
    }

    /** The entries a folder's switches add, by name: "All GeOre particles, Everything made from GeOre blocks". */
    static String rulesText(ResultTree.Node node) {
        Scanner scanner = scannerOf(node);
        return String.join(", ", node.rules.stream().map(scanner::entryName).toList());
    }

    /** A switch's tooltip while it is locked: the entries above it that hide it all. */
    private static Component lockedTooltip(ResultTree.Node node, String columnKey, ResultTree.Coverage coverage) {
        Scanner scanner = scannerOf(node);
        return Component.translatable(rowKey(node.kind, columnKey), String.join(", ", coverage.lockedBy().stream().map(scanner::entryName).toList()));
    }

    /** What Everywhere's switch does for [node]. */
    static Component everywhereTooltip(ResultTree.Node node, ResultTree.Coverage coverage) {
        if (coverage.locked()) return lockedTooltip(node, "locked_everywhere.tooltip", coverage);
        if (!node.isFolder()) return Component.translatable(rowKey(node.kind, "everywhere.tooltip"), scannerOf(node).name(node.name));
        return Component.translatable(rowKey(node.kind, "group_everywhere.tooltip"), rulesText(node));
    }

    /** What Here's switch does for [node]: hide it in Here's zone, or in zones fitted to it, and how many. */
    static Component hereTooltip(ResultTree.Node node, ResultTree.Coverage coverage) {
        if (coverage.locked()) return lockedTooltip(node, "locked_here.tooltip", coverage);
        String name = node.isFolder() ? rulesText(node) : scannerOf(node).name(node.name);
        Zone zone = Scan.hereZone();
        if (zone != null) return Component.translatable(rowKey(node.kind, node.isFolder() ? "group_zone.tooltip" : "zone.tooltip"), name, zone.name);
        String key = rowKey(node.kind, node.isFolder() ? "group_here_fitted.tooltip" : "here_fitted.tooltip");
        return Component.empty().append(Component.translatable(key, name)).append("\n").append(zoneCountText(node, coverage));
    }

    /** How many zones Here hides [node] in, or would if switched on. */
    static Component zoneCountText(ResultTree.Node node, ResultTree.Coverage here) {
        int count = Scan.hereZoneCount(node);
        String name = node.isFolder() ? rulesText(node) : scannerOf(node).name(node.name);
        String key = rowKey(node.kind, here.state() == ResultTree.State.ON ? "here_count_on" : "here_count_new");
        return count == 1 ? Component.translatable(key + "_one", name) : Component.translatable(key, name, count);
    }

    /** A key's tooltip, from its kind's scanner ({@link Scanner#tooltip}). */
    static Component rowTooltip(ResultTree.Node node) {
        ScanResult result = Scan.result(node.kind, node.name);
        return result == null ? Component.empty() : scannerOf(node).tooltip(result);
    }

    /** A mode button's tooltip: how [node]'s switches apply its rules now ([mode]), and whether a press changes it. */
    static Component modeTooltip(ResultTree.Node node, RuleMode mode, boolean locked) {
        String name = node.isFolder() ? rulesText(node) : scannerOf(node).name(node.name);
        Component tip = Component.translatable(mode.tooltipKey(), name);
        if (locked) tip = Component.empty().append(tip).append("\n").append(Component.translatable("filtercore.scan.mode_locked.tooltip"));
        else tip = Component.empty().append(tip).append("\n").append(Component.translatable("filtercore.scan.mode_switch.tooltip"));
        return tip;
    }

    /** Tooltip of a Grow to fit button: the zone's size now and after, and a warning if it hits the size limit. */
    static Component growTooltip(FilterKind kind, Zone zone, ZoneFit.Box grown) {
        Component tip = Component.translatable(rowKey(kind, "grow.tooltip"), zone.name, zone.sizeText(), grown.sizeText());
        return grown.capped() ? Component.empty().append(tip).append("\n").append(Component.translatable(rowKey(kind, "grow.capped"), Zone.MAX_SIZE)) : tip;
    }
}
