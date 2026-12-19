package filtercore.scan;

import filtercore.api.FilterKind;

/** A rule entry of one kind: "create:*" hides different things as a block entity entry and as a particle entry. */
public record KindEntry(FilterKind kind, String entry) {}
