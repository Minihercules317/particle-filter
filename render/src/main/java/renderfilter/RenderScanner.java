package renderfilter;

import filtercore.api.FilterKind;
import filtercore.api.KindMenu;
import filtercore.api.RuleMode;
import filtercore.api.Scanner;
import filtercore.scan.ResultTree;
import filtercore.scan.Scan;
import filtercore.scan.ScanResult;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;

/**
 * A render kind's part of the Scan page: the block entity or entity types drawn within the scan's radius, by the time
 * inside their renderers ({@link RenderScan}; one recording serves both kinds). That time is a floor: the buffer upload
 * and the GPU's work come later for all types together, so hiding a type saves more, often about twice as much.
 * Flywheel-drawn types are listed by count. Block entities' heading hides "*" in zones (every block entity there).
 */
final class RenderScanner implements Scanner {

    /** Block entities are frozen (the default, so nothing vanishes by surprise) or hidden; entities only hidden. */
    static final RenderScanner BLOCK_ENTITIES = new RenderScanner(RenderKinds.BLOCK_ENTITY, RenderKinds.BLOCK_ENTITY_MENU, List.of("*"),
        List.of(new RuleMode(RenderKinds.FROZEN_BLOCK_ENTITY, "renderfilter.mode.freeze", "renderfilter.mode.freeze.tooltip"),
            new RuleMode(RenderKinds.BLOCK_ENTITY, "renderfilter.mode.hide", "renderfilter.mode.hide.tooltip")));
    static final RenderScanner ENTITIES = new RenderScanner(RenderKinds.ENTITY, RenderKinds.ENTITY_MENU, List.of(), List.of());

    private final FilterKind kind;
    private final KindMenu menu;
    private final List<String> headingRules;
    private final List<RuleMode> modes;

    private RenderScanner(FilterKind kind, KindMenu menu, List<String> headingRules, List<RuleMode> modes) {
        this.kind = kind;
        this.menu = menu;
        this.headingRules = headingRules;
        this.modes = modes;
    }

    @Override
    public FilterKind kind() {
        return kind;
    }

    /** Starts the one recording both kinds share, unless the other kind's scanner already did. */
    @Override
    public void start(Vec3 at, int radius) {
        if (!RenderScan.running()) RenderScan.start(at, radius);
    }

    @Override
    public void stop() {
        RenderScan.stop();
    }

    @Override
    public List<ScanResult> finish() {
        return RenderScan.finish(kind);
    }

    /** Render Filter's texts, {@code renderfilter.scan.*}; a heading's tooltip and a type's id line per kind. */
    @Override
    public String key(String name) {
        if (name.equals("heading.tooltip")) return "renderfilter.scan.heading_" + kind.id() + ".tooltip";
        return "renderfilter.scan." + name;
    }

    @Override
    public String name(String key) {
        return menu.entryName(key);
    }

    @Override
    public String entryName(String entry) {
        return menu.entryName(entry);
    }

    @Override
    public int color(String key) {
        return menu.entryColor(key);
    }

    /** Renderer time per frame, or the count for types without any (Flywheel-drawn, or all hidden). */
    @Override
    public String measure(ResultTree.Node node) {
        if (node.weight >= 0.01) return String.format(Locale.ROOT, "%.2f ms", node.weight);
        if (node.weight > 0) return "<0.01 ms";
        return "×" + node.count;
    }

    @Override
    public List<String> headingRules() {
        return headingRules;
    }

    @Override
    public List<RuleMode> modes() {
        return modes;
    }

    /** The type's id, how many were drawn or hidden and what that cost at least, and which rules hid them. */
    @Override
    public Component tooltip(ScanResult result) {
        var tip = Component.empty().append(Component.translatable("renderfilter.scan.type_id_" + kind.id(), result.key())).append("\n");
        int drawn = result.count() - result.hiddenCount();
        String ms = String.format(Locale.ROOT, "%.2f", result.weight());
        if (RenderScan.drawnByFlywheel(kind, result.key())) {
            tip.append(Component.translatable("renderfilter.scan.row_flywheel", drawn, result.hiddenCount()));
        } else if (result.hiddenCount() == 0) {
            tip.append(Component.translatable("renderfilter.scan.row_drawn", drawn, ms));
        } else if (drawn > 0) {
            tip.append(Component.translatable("renderfilter.scan.row_mixed", drawn, result.hiddenCount(), ms));
        } else {
            tip.append(Component.translatable("renderfilter.scan.row_hidden", result.count()));
        }
        if (result.hiddenCount() == 0) return tip;
        List<String> by = Scan.hiddenBy(kind, result.key(), result.spawnBlocks().keySet(),
            Component.translatable("filtercore.scan.col_everywhere").getString());
        String rules = by.isEmpty() ? Component.translatable("renderfilter.scan.hidden_by_changed").getString() : String.join(", ", by);
        return tip.append("\n").append(Component.translatable("renderfilter.scan.hidden_by", rules));
    }
}
