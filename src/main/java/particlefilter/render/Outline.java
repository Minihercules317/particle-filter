package particlefilter.render;

import net.minecraft.world.phys.AABB;
import particlefilter.config.Zone;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * What the open menu makes stand out among the zone outlines this frame, set as one value ({@link ZoneRenderer#outline()}).
 * [highlighted] is the zone being edited or pointed at, [highlightedMore] more zones drawn like it (e.g. every zone of
 * one particle); both are drawn brighter and the other zones dimmer. [preview] is a zone that Here would create, not
 * yet added, and [previewMore] more of them (e.g. one per source of a particle). Each slot is replaced on its own.
 */
public record Outline(Zone highlighted, List<Zone> highlightedMore, AABB preview, List<AABB> previewMore) {

    /** Nothing stands out. */
    public static final Outline NONE = new Outline(null, List.of(), null, List.of());

    public Outline {
        if (highlightedMore == null) highlightedMore = List.of();
        if (previewMore == null) previewMore = List.of();
    }

    public Outline withHighlighted(Zone zone) {
        return new Outline(zone, highlightedMore, preview, previewMore);
    }

    public Outline withHighlightedMore(List<Zone> zones) {
        return new Outline(highlighted, zones, preview, previewMore);
    }

    public Outline withPreview(AABB box) {
        return new Outline(highlighted, highlightedMore, box, previewMore);
    }

    public Outline withPreviewMore(List<AABB> boxes) {
        return new Outline(highlighted, highlightedMore, preview, boxes);
    }

    /** The zones drawn brighter. */
    public Set<Zone> focus() {
        Set<Zone> focus = new HashSet<>(highlightedMore);
        if (highlighted != null) focus.add(highlighted);
        return focus;
    }

    /** The boxes Here would create, [preview] first. */
    public List<AABB> previews() {
        List<AABB> previews = new ArrayList<>();
        if (preview != null) previews.add(preview);
        previews.addAll(previewMore);
        return previews;
    }
}
