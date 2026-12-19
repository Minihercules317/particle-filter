package filtercore.api;

/**
 * One way a kind's scan rows may apply their rules ({@link Scanner#modes}): the kind their Everywhere and Here switches
 * add entries to, and how the row's button reads. Each mode's entries are a kind of their own, saved, listed and
 * compiled like any other kind's, so a module reads each mode's rules from its kind. Render Filter's block entities:
 * Freeze (drawn from a still copy) or Hide.
 *
 * @param kind       the kind entries go to in this mode; takes the same entries as the scanner's own kind
 * @param labelKey   the language key of the row button's text ("Freeze")
 * @param tooltipKey the language key of the button's tooltip, with %s the row's name: what this mode does
 */
public record RuleMode(FilterKind kind, String labelKey, String tooltipKey) {}
