# Filter Core: handoff

Written by Claude (Claude Code), 2026-12-18. Read the repo's `CLAUDE.md` first, then `design/filter-core.md` (the
design, the order of work and the build/release facts), then this.

## Goal
The owner's words (2026-12-18): "It is time to start working on Filter Core." Particle Filter becomes a shared core
mod (`filtercore`) plus filter mods built on it: Particle Filter first, Render Filter second (its prototype lives in a
private repo, parked until the core can carry it), Sound Filter later. Done when Particle Filter ships on a separate
Filter Core jar and Render Filter runs as a module, with every step tested.

## Owner's decisions (2026-12-18)
- Filter Core is its own CurseForge project and jar, a required dependency of each filter. Not jar-in-jar.
- One repo: core, Particle Filter and Render Filter all live in `particle-filter`. Render's code goes public when it
  moves in.
- Shared zones and one menu. A zone holds entries of every kind; each filter adds pages, a zone-editor section and
  settings.
- Render Filter is the second module, proving the core before any release.

## Done (branch `feature/filter-core`, local only)
- `d013455` step 1.1: `world/WorldKey` (game-free current world and dimension, with change listeners) and
  `world/GameWorld` (reads them from the game). `ParticleFilter.init` registers the reactions in today's order:
  move legacy zones, rebuild the rules, forget the last page, reset the scan. `FilterRules` has no world state now.
- `351ab64` step 1.2: `PfConfig.onRulesChanged` listeners (on load and on every rule, zone or mode change) and
  `PfConfig.setTagSource`. `config` no longer imports `FilterRules`; it still imports `ParticlePattern`, which moves
  in step 2.
- `79ec9d8` the design doc, with the looked-up build and release facts.
- Verified at `351ab64`: 208 unit tests on both versions, and in-game `runClientTest` 26 of 26 on both versions.

## In progress
Nothing. The working tree is clean, apart from the old untracked `benchmarks/` leftovers (not ours, leave them).

## Next steps
1. **Step 1.3.**
   - Move the zone palette (`Theme.ZONE_COLORS`, `NEW_ZONE`, `zoneColor`) and `Theme.mix` out of `gui`, beside
     `Zone`. Test first that the palette length equals `Zone.COLOR_COUNT`.
   - Replace `instanceof PfScreen` in `ZoneRenderer` and `MenuWalking` with a menu-open check the gui registers.
   - Replace `ZoneRenderer`'s per-frame outline statics with one outline value.
   - Pixel compare before and after: same zones, camera, GUI scale, mouse parked. Use the mouse on a Scan row, off
     every row, on a Hidden-page zone heading, and with the zone editor open.
2. Step 1.4: a `targetedBlock()` helper outside the root class (`GameWorld` is a natural home), local loggers in
   `scan`, and a `ModNames` lookup the loader installs (`RuleNames` and `ScanPage.label` stop importing `loader`).
3. Step 1.5: a spawn-observer hook. `ParticleEngineMixin` calls registered observers instead of `ParticleScan`.
   Check in game on both builds.
4. Step 1.6: registries for keys, tick actions, commands, pages (`ParticleFilterScreen.Tab` → registry), settings
   rows and guide sections.
5. Then steps 2–5 in `design/filter-core.md`.

## Gotchas
- Static listener lists. Tests that add a listener must remove it afterwards: `onChange` and `onRulesChanged`
  return a remover. Tests that set a world must reset it with `WorldKey.set(null, null, null)`.
- Unit tests get no `FilterRules` rebuild unless they register `PfConfig.onRulesChanged(FilterRules::rebuild)`
  themselves.
- Stonecutter branches keep their source in `<branch>/src/`, so step 3 moves `src/` into `core/` and `particle/`.
- On Forge 1.20.1 every mod's client setup runs at once. The core must read its module registry lazily, or at load
  complete.

## How to verify
- `mise exec -- ./gradlew test`: unit tests on both versions. Count them from
  `versions/<v>/build/test-results/test/*.xml`.
- `mise exec -- ./gradlew :1.21.1-neoforge:runClientTest`, then `:1.20.1-forge:runClientTest`. The log should say
  "26 of 26 passed".

## Running in the background
Nothing.
