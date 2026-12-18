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
- `100c6ef` step 1.3: `config/ZoneColors` (palette, `NEW_ZONE`, `of(zone)`, `mix`; `Theme.mix` forwards to it; a test
  pins the palette length to `Zone.COLOR_COUNT`). `render/MenuState`: "menu open" and "typing" checks the gui
  registers (`PfScreen.registerMenuState`, called in `ParticleFilter.init`), read by `ZoneRenderer`, `MenuWalking` and
  the flush in `onClientTick`. `render/Outline`: one value for what the menu makes stand out
  (`ZoneRenderer.updateOutline(o -> o.withHighlighted(zone))`), replacing the four statics. `render` no longer imports
  `gui`.
- `b83317b` step 1.4: `GameWorld.targetedBlock()` (out of the root class), `ParticleScan` logs through its own
  logger, and `gui/ModNames` is game-free: each loader entry installs the `ModList` lookup with `ModNames.install`
  before `ParticleFilter.init` (`loader/ModNames` is gone). Only the root class and `loader` import `ParticleFilter`
  or `loader` now. Verified: 220 unit tests on both versions (3 new in `ModNamesTest`), `runClientTest` 26 of 26 on
  both. No pixel compare: no layout changed. Mod display names other than Minecraft aren't seen by any in-game test
  (only Particle Filter and the test mod are loaded), so the installed lookup is checked by reading it.
- `c8fb400` step 1.5: `filter/SpawnObservers`, a game-free list of observers (`isObserving`, `spawned(key, typed, x, y, z,
  hidden)`, kept in a volatile array for the hot path; `add` returns a remover). `ParticleEngineMixin` asks
  `SpawnObservers.anyObserving()` and tells them each spawn, instead of calling `ParticleScan`; the breaking/mining
  skip checks `anyObserving()` too. `ParticleScan.record` is gone: `ParticleScan.observer()` records while a scan runs
  and `ParticleFilter.init` adds it. `mixin` no longer imports `scan`. Verified: 224 unit tests on both versions (4 new
  in `SpawnObserversTest`), `runClientTest` 26 of 26 on both. No pixel compare: no layout changed.
- `834eafd` step 1.6: `api/Registry` (ordered, thread-safe, `add` returns a remover, `all()` a snapshot) and
  `api/ModuleRegistries`: `KEYS`, `TICK`, `COMMANDS`, `PAGES` (`api/MenuPage`: id, title key, factory), `SETTINGS`
  (`api/SettingSwitch`) and `GUIDE` (section keys). `ParticleFilter.init` adds everything in today's order; the loader
  entries register `KEYS`, and call `ModuleRegistries.tick()` and `registerCommands`. `ParticleFilterScreen.Tab` is
  gone: pages come from `PAGES` and are opened by id (`ScanPage.ID`, `HiddenPage.ID`, `ZonesPage.ID`); each page
  gives its sidebar `badge()`; `pageId()` says which is shown. `SettingsScreen` and `GuideScreen` read `SETTINGS` and
  `GUIDE`. New in-game test: `/particles hidden` and `/particles zones` open those pages (through
  `ClientCommandHandler.runCommand`). Verified: 229 unit tests on both versions (5 new in `RegistryTest`),
  `runClientTest` 27 of 27 on both, and a pixel compare of nine scenes (each page and its badges, the last page
  reopened, a hovered and a clicked sidebar button, a running scan's badge, the guide, the settings): no opaque pixel
  changed and no pixel differs by more than 1 level on either version (see "How to verify" for why not 0).
- Verified at `100c6ef`: 217 unit tests on both versions, in-game `runClientTest` 26 of 26 on both versions (27 with
  the temporary pixel test), and a pixel compare: nine scenes (Scan row hovered and not, Hidden-page zone heading,
  Zones row, zone editor with and without lines to zones, outlines with no menu), identical before and after on both
  versions. The pixel test was temporary and isn't committed; how it was set up is under "How to verify".

## Open questions for the owner
- Push `feature/filter-core` (repo is public)? The owner answered "not yet" on 2026-12-18 (after step 1.5). Don't
  push until they say so; ask again at a natural milestone.

## In progress
Nothing. The working tree is clean, apart from the old untracked `benchmarks/` leftovers (not ours, leave them).

## Next steps
Step 1 (cut the package edges) is done.
1. Step 2 in `design/filter-core.md`: make the data kind-aware, still one jar, with particles the only kind. Start
   with `FilterKind` + `EntryPattern` + per-kind compiled rules (`FilterRules` becomes the particle kind's facade),
   then `Zone` entries per kind, test first that a 1.3.0 file loads the same and saves its particle entries readably.
2. Then steps 3–5.

## Gotchas
- Static listener lists. Tests that add a listener must remove it afterwards: `onChange` and `onRulesChanged`
  return a remover. Tests that set a world must reset it with `WorldKey.set(null, null, null)`.
- Unit tests get no `FilterRules` rebuild unless they register `PfConfig.onRulesChanged(FilterRules::rebuild)`
  themselves.
- Stonecutter branches keep their source in `<branch>/src/`, so step 3 moves `src/` into `core/` and `particle/`.
- On Forge 1.20.1 every mod's client setup runs at once. The core must read its module registry lazily, or at load
  complete. `ModuleRegistries` is read only when the game asks (keys, commands, ticks) or a menu opens.
- Registration order is the order everything shows and runs in: sidebar pages, settings, guide sections, keys in
  Controls, and tick work. Today `TICK` interleaves core work (`GameWorld.update`, the flush, pending screens) with
  particle work (`ParticleScan.tick`, its keys). When the core and Particle Filter split (step 3), the core's own tick
  work and pages need a fixed place, and pages from several modules need an order of their own (a sort key), since
  modules register in no fixed order.

## How to verify
- `mise exec -- ./gradlew test`: unit tests on both versions. Count them from
  `versions/<v>/build/test-results/test/*.xml`.
- `mise exec -- ./gradlew :1.21.1-neoforge:runClientTest`, then `:1.20.1-forge:runClientTest`. The log should say
  "27 of 27 passed".
- Pixel compare for a GUI step (as in 1.3): a temporary `pftest/PixelTests` registered in `Runner`, run with
  `-Ponly=pixel` on the commit before and after. It sets the window to `new PfConfig.Window(140, 110, 500, 250)` so
  the world shows above and left of it, makes zones at `(-2,93,3) 3×2×3`, `(3,92,3) 3×2×3`, `(6,92,3) 2×3×2`,
  `(7,90,-4) 3×3×3`, scans smoke at `(-5,94,4)` and flame at `(-1,94,4)` (flame hidden in the first zone), waits 100
  ticks for the particles to die, then screenshots each scene twice, 30 ticks after moving the mouse. Compare with
  PIL `ImageChops.difference(...).getbbox()`. Delete the test and the `Runner` line before committing.
- The step 1.6 pixel test is saved at `/home/mini/Work/notes/particle-filter/PixelTests.java` (scenes: each page with
  its badges, the last page reopened, a hovered and a clicked sidebar button, a running scan, the guide, the
  settings); its header says how to drop it in. For step 2's grouped Hidden page and zone editor, add those scenes.
- Pixel compare caveats (step 1.6): run "before" in this checkout, not a git worktree (stash the work with
  `git stash push -u -- src CLAUDE.md`, back up `src/` first, pop it after): a worktree's fresh run folder gave
  different world shading. Turn clouds off in the test (`MC.options.cloudStatus().set(CloudStatus.OFF)`). Even then the
  world behind the menu shaded ±1 level differently between the old and new code (the window is 95% opaque, `0xF2`),
  while repeat runs of the same code matched exactly; the cause wasn't found. So when the whole image differs, check
  that no pixel differs by more than 1 and that no opaque card pixel (`0xFF1A1D23`) changed: a real change to the
  menu changes text and cards by far more than 1.

## Running in the background
Nothing.
