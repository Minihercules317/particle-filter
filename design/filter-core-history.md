# Filter Core: step history

Written by Claude (Claude Code), 2026-12-18. What each commit on `feature/filter-core` did and how it was verified, in
detail. `design/HANDOFF.md` has the summary; read this only when a step's details matter.

> Names: on 2026-12-21 `PfConfig` became `CoreConfig`, `PfScreen` `BaseScreen` and `ParticleFilterScreen`
> `FilterMenuScreen`, and the core's logger "Particle Filter" became "Filter Core". This document keeps the names
> of its time.

## Commits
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

## Step 3: two jars (2026-12-18)
- Lookups first, on Stonecutter 0.9.8's source (commit `73632f32`) and a scratch build: a tree of only named branches
  works, branch nodes take build scripts relative to the branch folder (so `../build.<loader>.gradle.kts` shares the
  root's), the root properties file is shared with per-branch tables via automatic tags, `sc.node.sibling("core")`
  finds the core's node, and switching versions rewrites every branch. Recorded in `design/filter-core.md`.
- `8a6ebbc` step 3.1: `filtercore.FilterCore.init` registers the core's own keys (open menu, outlines, cycle mode,
  Show All), tick work, Hidden and Zones pages, settings switches, guide sections, world-change wiring and config load;
  `ParticleFilter.init` only the particle kind's. `Registry.add(order, entry)`, sorted stably. Controls sorts keys by
  name (checked in 1.21.1's `KeyBindsList` / `KeyMapping.compareTo`), so key order doesn't matter. `KindRules.of`
  creates under `rebuildAll`'s lock. The core keys' lang lines and the category moved to the core's file. New in-game
  test pins the page, settings and guide order. 269 unit tests, 28 of 28 in-game on both versions.
- `660d6fb` step 3.2: `filtercore.mixin.KeyboardInputMixin` in `filtercore.mixins.json`; one refmap for both configs
  while one jar. New in-game test: the walking hook is merged into `KeyboardInput`. 29 of 29 on both.
- `ad40b25` step 3.3: `filtercore.TestKinds.PARTICLE` in the core's tests; the 1.2.0 golden test moved to
  `ScanSettingsTest` as a load and save (so the zone also gets its `"color": 0`, as in a real save);
  `ParticlePatternTest` checks the real kind matches. 270 unit tests.
- `c29e8e2` step 3.4: the split. 108 files moved with `git mv`. MDG puts the core's jar on Particle Filter's runtime
  classpath (project dependency) and its source set in the runs' `mods {}`; the game still loads `filtercore` once.
  On Forge, Particle Filter's `mixin { config("filtercore.mixins.json") }` names the core's config for the dev runs.
  Unit tests 200 core + 70 Particle Filter per version; runClientTest 29 of 29 on both; the jars' metadata,
  manifests and refmaps checked; the version switch round-trips both branches. `mc-deploy` (toolbox `1696007`)
  installs both jars when the repo has `core/src`.
- `577fae7` step 3.5: `PfConfig.load(file, oldFile)`. Five file tests, one in-game test; a one-off run with a seeded
  `particlefilter.json` logged the move and left the file byte for byte. 205 core + 70 Particle Filter unit tests per
  version; runClientTest 30 of 30 on both.

- Missing-core check (2026-12-18, Claude; temporary build changes, reverted, nothing committed): with the core
  `compileOnly` and left out of the `client` run's `loadedMods`, both loaders refuse to start and name it. NeoForge
  1.21.1 logs `Mod ID: 'filtercore', Requested by: 'particlefilter', Expected range: '[1.0.0,)', Actual version:
  '[MISSING]'` and shows its loading-error screen: "Mod particlefilter requires filtercore 1.0.0 or above / Currently,
  filtercore is not installed". Forge 1.20.1 logs the same sorter error. Its dev run then crashes instead, because dev
  runs name the mixin configs on the command line (`--mixin.config particlefilter.mixins.json`) and Mixin can't find a
  rejected mod's config. So it was rerun as a player would have it: the reobfuscated jar alone in
  `run/1.20.1-forge/mods/`, no configs on the command line. That shows the same error screen text as NeoForge.
  `mods.toml` needed no change.

## Step 4: Render Filter as a module (2026-12-18, under way)
- Versions looked up from the publishers' Maven metadata, the Modrinth API and GitHub releases: no change taken
  (details in `design/filter-core.md`, step 4).
- `ecee305` 4.1: the proof of concept moved in unchanged as branch `render`; its metadata became templates (`mods.toml`,
  mixin config, `pack.mcmeta`), requiring `filtercore` (AFTER) and Flywheel `[1.0.0,2.0.0)`. `runBench -Ponly=check`
  17 of 17 with the core loaded beside it.
- `92923ff` 4.2: test first `ResolvedRulesTest` (5 tests, both versions), then `ResolvedRules` and
  `KindRules.Snapshot.resolve`; `KindRules.snapshot()` public. Render Filter compiles its `RenderRules` on its first
  tick and whenever either kind's snapshot object changes. `FlywheelHook.refresh` looks through every loaded chunk
  within render distance (+1) of the camera, not only the zones' chunks. Bench: 8 new saved-rules checks; check 25 of
  25, mixed 132 of 132 (the proof of concept's 146 were these plus the 14 wheel checks; only tick counts differ).
  Unit tests 210 core + 70 Particle Filter per version; runClientTest 30 of 30 on both.
- `12d1010`, `b91f463`, `8454585`: the owner's answers recorded (findings stay private; "1B" a bare `*` for block
  entities in zones only; "2C" one Scan page for every kind) and 4.3 planned in stages.
- `321321e` 4.3a: the Scan page moved to the core (`api/Scanner`, `ModuleRegistries.SCANNERS`, `scan/Scan`,
  `ScanResult`, `KindEntry`, a kind-generic `ResultTree`, `FittedZones` and `Regroup` keyed by kind and entry,
  `ScanSettings` as the flat section `scan`); Particle Filter keeps `ParticleScanner`. Page texts come from the only
  scanner's keys while there is one, else the core's `filtercore.scan.*`. Pixel compare: 15 scenes identical
  (the 11 earlier ones and 4 new Scan-page scenes: Zone options open, a hovered row, Here on, a folder closed; the
  saved `PixelTests.java` now has them). Two new `RegroupTest`s (kinds kept apart, kinds not given left out). Unit
  tests 247 core + 35 Particle Filter per version (the scan's tests moved to the core); runClientTest 30 of 30 on both.
- `3711ec3` 4.3b: `FilterKind.anyInZones`; `EntryPattern` reads a bare `*` only for such a kind (`isZoneOnly`);
  `KindRules` ignores it under Everywhere with a warning; `PfConfig` refuses to hide it everywhere. Five tests, test
  first. 252 core tests per version.
- `29cb632` 4.3c: `RenderScanner` (one per render kind) fed by `RenderScan`, which the profiler's hooks call with each
  object and its position. While a scan runs every renderer call is pushed on the profiler's stack, so nested calls
  balance, and only those within the radius are timed for it. When it ends, every loaded block entity and entity
  within the radius that made no renderer call (Flywheel-drawn or out of view) is added untimed: a first bench run
  looking straight down listed only the few wheels in view on the renderer path. `block_entity` takes `*` in zones;
  its heading shows even alone (its Here switch is the only way to hide `*`); a row with no weight has no bar. Bench
  `check` 31 of 31 (6 new scan checks: the wheels within 8 blocks listed on both paths, nothing outside, the heading
  hides `*` with Here, a type's Everywhere, hidden ones listed as hidden, renderer time above 0), `mixed` 132 of 132.
  Unit tests 252 + 35 on both versions; runClientTest 30 of 30 on both.
- `9cac401` 4.3d: `renderfilter.guide.scan`; the bench screenshots the Scan page and the guide.
- 4.4 (2026-12-19, nothing to commit but notes): `runBench -Ponly=check,mixed,mixedperf` 163 of 163; with
  `-Pshaders=true -Pside=3` 110 of 110 (the proof of concept's shader run had the same 110). The world-copy test in the
  Prism copy `ATM10SKY-rftest` with Filter Core, the split Particle Filter and Render Filter 0.1.0 in place of the proof
  of concept's jar: 4 runs (2 spots, shaders off and on), the same top types in the same order as on 12-18, the same
  floor with everything hidden, the profiler still about 2× low. Raw files and the table are in the private repo
  (`results/2026-12-19/`, `FINDINGS-2.md`).
- Freeze prototype (2026-12-19, owner: "prototype freezing first, then we'll see about 4.5"): `RenderFreeze`, test
  rules only. Writing recordings into the frame's buffers again saved nothing (with shaders it was slower than
  Create's own renderer); uploading each recording once and drawing it from the GPU works with and without shaders
  (Iris's shadow pass through a `@Pseudo` mixin). Bench `-Ponly=freeze` all checks pass with and without shaders
  (after two fixes: light changes patch the copy instead of re-recording; server data re-records only if changed).
  The world copy (4 runs): close to hiding for few heavy objects, about half or less for many small ones (one draw
  call each). Numbers and raw files in the private repo (`FINDINGS-2.md`, `results/2026-12-19/freeze/`).
