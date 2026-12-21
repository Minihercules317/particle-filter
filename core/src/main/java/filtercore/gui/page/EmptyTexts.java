package filtercore.gui.page;

/**
 * Which title an empty Scan or Hidden page shows, kept apart from the drawing so tests can check the choice. With no
 * filter mod installed, Filter Core alone can't scan or hide anything, so both pages say that rather than "Nothing
 * found" or "Nothing is hidden yet".
 */
final class EmptyTexts {
    /** The title shown on both pages while no filter mod is installed; its text is the same key plus ".body". */
    static final String NO_FILTER = "filtercore.no_filter";

    private EmptyTexts() {
    }

    /**
     * The empty Scan page's title, given how many [scanners] the filters added, whether a scan is [running] and
     * whether one has [scanned] (a target was chosen): {@link #NO_FILTER}, or the name of the page's own text
     * ({@code empty_running}, {@code empty_first}, {@code empty_none}).
     */
    static String scan(int scanners, boolean running, boolean scanned) {
        if (scanners == 0) return NO_FILTER;
        if (running) return "empty_running";
        return scanned ? "empty_none" : "empty_first";
    }

    /** The empty Hidden page's title, given how many [kinds] the filters added. */
    static String hidden(int kinds) {
        return kinds == 0 ? NO_FILTER : "filtercore.hidden.empty";
    }
}
