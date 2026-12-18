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
- `62b3394` step 2.1: `api/FilterKind` (id, `sourcePart`, `classNames`) and `filter/EntryPattern`, the entry grammar for
  any kind (`id`/`source` instead of `particle`/`block`; `EntryPattern.TagCheck`; `idOf`/`sourceOf` split keys;
  `everythingFrom(source)` makes `*@source`). `ParticlePattern` is now the particle facade: `KIND`, `parse`, `covers`,
  `entryMatches`, and `blockEntry`/`typedEntry`/`enterEntry` (moved out of `PfConfig`). 5 new tests in
  `EntryPatternTest` (a kind with no source part or class names); `ParticlePatternTest` now holds the moved
  block/Enter tests.
- `7e0f6ff` step 2.2: entries per kind. `config/Entries` (one kind's `on`/`off`); `Zone.on(kind)`, `off(kind)`,
  `set(kind, on, off)`; `Zone.particles`/`disabledParticles` are package-private now. Every `PfConfig` entry method takes
  a `FilterKind` (`hiddenEverywhere(kind)`, `disabledEverywhere(kind)`, `setHiddenInZone(zone, kind, entry, hidden)`...),
  and grouping (`hide` dropping covered entries) uses that kind's grammar. Saved layout: the particle kind stays in
  1.3.0's fields; other kinds under top-level `everywhere` and a zone's `entries`, `{"<kind>": {"on": [], "off": []}}`,
  dropped while empty (in `toJson`); kinds no mod adds are kept. Test first: `PfConfigTest.FILE_130`, a full 1.3.0
  file, is saved again byte for byte (checked against the code before the change too, so the golden text is what
  1.3.0 writes). 11 new tests (`ZoneTest`, `PfConfigTest`, `PfConfigFileTest`).
- `2967a11` step 2.3: `filter/KindRules`: per-kind `Rules`/`ZoneBox`/`Snapshot` (moved from `FilterRules`), one
  volatile snapshot per kind; `KindRules.of(kind)` gives the same instance per kind id and compiles it at once;
  `rebuildAll()` makes one fresh `GameTags` (now its own class) for every kind; Show All and `tags()` are shared.
  `FilterRules` keeps its static API for the particle kind. `ParticleFilter.init` wires `KindRules::rebuildAll` and makes
  the particle kind's rules there (not on first use, which can be on a particle-spawning thread). 6 new tests in
  `KindRulesTest`.
- Verified at `2967a11`: 251 unit tests on both versions (22 new in step 2), `runClientTest` 27 of 27 on both. No pixel
  compare: no layout changed (the menu shows the particle kind exactly as before).
- `78c448c` step 2.4: config sections and unknown members. `PfConfig.parse` reads the file as a `JsonObject`; members
  `Data` doesn't read are kept (`Data.unknown`, `Zone.unknown`, and a section's own leftovers) and written back after
  the known ones (`config/JsonMembers`); `RETIRED_MEMBERS` (`diagnosticSeconds`) are dropped. Output keeps 1.3.0's
  member order (`MEMBER_ORDER_130`). `PfConfig.section(id, type, flat)` gives a module a `Section<T>` (`get()`,
  `save()`): an object under its id, or with `flat` top-level members; registered sections are read at every parse,
  and one added after the load reads its members from what was kept. `config/IntSetting(min, max, default)`.
  `scan/ScanSettings` holds the scan length and radius, source distance, zone count, merge % and Zone options (moved
  out of `PfConfig`, with their `MIN_`/`MAX_`/`DEFAULT_` constants now `ScanSettings.SECONDS.min()` and so on);
  `ParticleFilter.init` calls `ScanSettings.register()` before the load. Tests first: golden 1.2.0 file
  (`FILE_120` → `FILE_120_SAVED`, checked against the code before the change), unknown members through parse/save and
  load/save; `PfConfigSectionTest` (7), `IntSettingTest` (3), `ScanSettingsTest` (4, the old clamping tests moved
  there). Config file tests that used scan length as "a setting that saves" use the window now.
- Verified at `78c448c`: 261 unit tests on both versions, `runClientTest` 27 of 27 on both. No pixel compare: no layout
  changed.
- `344595d` step 2.5: the Hidden page, zone editor and Zones counts grouped by kind. `api/KindMenu` (a kind's name key,
  entry names, dot colors, and the Hidden page's add box with its buttons and Enter), `ModuleRegistries.KINDS`,
  `gui/KindGroups` (pure: groups, counts, whether to show kind names). `PfScreen.kindRow` names a kind above its
  entries, only once more than one kind is added. `gui/ParticleKindMenu` is the particle kind's (`Theme.entryColor`
  moved there as `color`; `ThemeTest` became `ParticleKindMenuTest`). `PfConfig.zoneEditedByHand(zone)` and
  `onZoneEditedByHand` replace the zone editor's call to `ParticleScan.stopFitting`. Tests: `KindGroupsTest` (3), a
  `PfConfigFileTest` for the event. Pixel compare: 11 scenes (the step 1.6 ones plus the zone editor with entries
  switched on and off, and an empty one; the Hidden page with group, tag, class-name and switched-off entries)
  identical before and after on both versions. Also screenshotted, not compared: a fake second kind, which shows the
  kind names and summed counts.
- `605548b` step 2.6: packages split. `filtercore.*`: api, config, `filter/EntryPattern`, `KindRules`, `GameTags`,
  world, render, the menu shell, Hidden and Zones pages, zone editor, guide, settings, widgets, `ModNames`,
  `MenuWalking`, `scan/SpawnRecorder`, `ZoneFit`. `particlefilter.*`: `ParticleFilter`, loader, mixins,
  `ParticleKey`, `ParticlePattern`, `FilterRules`, `SpawnObservers`, `ParticleScan`, `ScanSettings`, `FittedZones`,
  `Regroup`, `ResultTree`, `ScanPage`, `RuleNames`, `ParticleKindMenu`. Tests moved with their classes. Core code
  imports nothing from `particlefilter` (grep `particlefilter\.` in `src/main/java/filtercore`). `SpawnRecorder` and
  `KindRules.Snapshot`/`compile` are public now; `FilterRulesTest` no longer reads the snapshot's insides.
- `d836ef9` step 2.7: lang keys split by mod. `assets/filtercore/lang/en_us.json` (87 `filtercore.*` keys) and
  `assets/particlefilter/lang/en_us.json` (112: `particlefilter.*` and every `key.particlefilter.*` keybind name,
  kept so `options.txt` binds survive). A key's prefix follows the feature's owner, even where `ParticleFilter`
  still registers it (Hidden/Zones tabs, both settings, outlines, Show All, the guide's Hidden page, Zones and
  Active rules sections). Every key kept its text (checked by script), and every key literal in the code names a
  key. `LangFilesTest` (2) checks the prefixes; `FilterModeTest` reads the core file. Pixel compare against 2.5's
  shots: identical on both versions, so the game loads both files from the one jar.
- Verified at `d836ef9`: 267 unit tests on both versions, `runClientTest` 27 of 27 on both (also at `344595d` and
  `605548b`), `build buildAndCollect` makes both jars (at `605548b`; the Forge refmap still maps both mixins).
- Verified at `100c6ef`: 217 unit tests on both versions, in-game `runClientTest` 26 of 26 on both versions (27 with
  the temporary pixel test), and a pixel compare: nine scenes (Scan row hovered and not, Hidden-page zone heading,
  Zones row, zone editor with and without lines to zones, outlines with no menu), identical before and after on both
  versions. The pixel test was temporary and isn't committed; how it was set up is under "How to verify".

## Open questions for the owner
- Push `feature/filter-core` (repo is public)? The owner answered "not yet" on 2026-12-18 (after step 1.5) and said again
  to ask first when starting step 2. Don't
  push until they say so; ask again at a natural milestone.

## In progress
Nothing. The working tree is clean, apart from the old untracked `benchmarks/` leftovers (not ours, leave them).

## Next steps
Steps 1 and 2 are done.
1. Step 3, split the build into two jars (`design/filter-core.md`). Before it: look up how Stonecutter branches work
   (the design says branches, not new trees) and how ModDevGradle runs two mods in one dev client, rather than
   guessing. Things step 2 left for step 3:
   - Registrations for core features still live in `ParticleFilter.init`: the Hidden and Zones pages, the open-menu,
     outlines, cycle-mode and Show All keys, both settings switches, the core guide sections, the world-change
     wiring, `PfConfig.load`, the core tick work. They move to the core's own setup, which needs a page order
     (sort key) so Scan stays first.
   - `KeyboardInputMixin` (core feature) is still in `particlefilter.mixin`; it moves to the core's own mixin config.
   - The core's unit tests use the particle kind as their example (the 1.3.0 golden files are particle entries);
     with two source sets they need the particle module on the test classpath, or a test kind.
2. Then steps 4–5.

## Gotchas
- Config sections are a static registry. A test that adds one must take it out (`PfConfig.removeSection`, package-
  private), or every later parse in that JVM reads it and writes its defaults (that broke the golden tests once). Keep
  section tests in `PfConfigSectionTest`, apart from the golden files.
- `Zone.on(kind)` / `PfConfig.Data.on(kind)` for a kind with no entries yet adds an empty `Entries` in memory; `toJson`
  drops empty kinds before writing. The particle kind is matched by id (`Entries.PARTICLE_KIND = "particle"`): its
  lists are the 1.3.0 fields. A hand-written `"particle"` under `entries`/`everywhere` is merged into them on load.
- `KindRules` is a static registry: a test's kind stays registered for later tests (harmless; it gets rebuilt too).
  Two `FilterKind`s with one id but different flags throw.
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
- The pixel test is saved at `/home/mini/Work/notes/particle-filter/PixelTests.java` (scenes: each page with its
  badges, the zone editor with entries and empty, the last page reopened, a hovered and a clicked sidebar button, a
  running scan, the guide, the settings); its header says how to drop it in. Its imports and keys are as of step 2.7;
  for a "before" run on a commit older than `605548b`, put the `particlefilter.*` names back.
- Pixel compare caveats (step 1.6): run "before" in this checkout, not a git worktree (stash the work with
  `git stash push -u -- src CLAUDE.md`, back up `src/` first, pop it after): a worktree's fresh run folder gave
  different world shading. Turn clouds off in the test (`MC.options.cloudStatus().set(CloudStatus.OFF)`). Even then the
  world behind the menu shaded ±1 level differently between the old and new code (the window is 95% opaque, `0xF2`),
  while repeat runs of the same code matched exactly; the cause wasn't found. So when the whole image differs, check
  that no pixel differs by more than 1 and that no opaque card pixel (`0xFF1A1D23`) changed: a real change to the
  menu changes text and cards by far more than 1.

## Running in the background
Nothing.
