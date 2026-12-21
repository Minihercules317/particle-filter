# Changelog

All code in this project is written by Claude (Anthropic's AI model); see the README's "Who did what" section.

## Unreleased

First release. Render Filter freezes or hides the rendering of chosen block entities (machines, chests, signs, cables…) and entities, everywhere or only inside zones you choose, to win back frame time where many of them are drawn. It changes only how they look: everything keeps working. Client-side only, for NeoForge 1.21.1. Requires Filter Core, which provides the menu, the zones and the rules it shares with Particle Filter.

- Press Scan in the menu (`/filter`) while looking at a busy spot: the Scan page lists the block entity and entity types within its radius by what drawing them cost per frame, beside anything else installed filters scan
- Freeze, the default for block entities, keeps a type visible but still: it is drawn from a copy of how it looked, which costs much less than redrawing it every frame. A chest no longer opens on screen, a water wheel stops turning. The copy is drawn again when the block changes, when the server sends it new data, or when you come nearer than it was recorded from
- Hide stops drawing a type at all and saves the most. Entities can only be hidden. Every block entity in a zone can be frozen or hidden at once from the Block entities heading, but never everywhere, and never every entity, so mobs don't vanish
- Switch a type between Freeze and Hide with the button beside it, on the Scan page, the Hidden page and in the zone editor. The Hidden page's box freezes a block entity type you type in, or every one of a mod with `mod:*`
- Works with and without shaders (Iris and Sodium), and with Flywheel, which Create uses to draw its machines

Known limitations:

- Freezing saves nothing for the types Flywheel draws (Create's machines when Flywheel is on, as it is without shaders): Flywheel already draws them cheaply and without their renderer, so they keep moving. Hide them instead if they cost you frame time
- The time a scan shows is a floor: hiding a type usually saves more, often about twice as much
- Frozen block entities show no cracks while you break them, and their see-through parts may sort differently against things behind them
