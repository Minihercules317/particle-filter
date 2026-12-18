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
Details of every commit and its verification: `design/filter-core-history.md`.
- Step 0: `79ec9d8` the design doc with the looked-up build and release facts.
- Step 1, cut the package edges (one jar): `d013455` world key and change event, `351ab64` config change listeners,
  `100c6ef` zone colors / menu-open check / one outline value, `b83317b` targeted block, local loggers, `ModNames`
  lookup, `c8fb400` spawn observers, `834eafd` registries (keys, tick, commands, pages by id, settings, guide).
- Step 2, kind-aware data (one jar, particles the only kind): `62b3394` `FilterKind` + `EntryPattern`, `7e0f6ff`
  entries per kind (particle entries stay in 1.3.0's fields; a 1.3.0 file saves byte for byte), `2967a11`
  `KindRules` (`FilterRules` = particle facade), `78c448c` config sections + unknown members kept (`ScanSettings`),
  `344595d` Hidden page / zone editor / Zones counts grouped by kind (`KindMenu`, `ModuleRegistries.KINDS`),
  `605548b` packages split into `filtercore.*` / `particlefilter.*`, `d836ef9` lang files per mod. Notes commits in
  between.
- Verified at `d836ef9`: 267 unit tests on both versions, `runClientTest` 27 of 27 on both, pixel compares identical
  at 2.5 and 2.7 (and at 1.3 and 1.6), both jars build.
- Step 3 (two jars), started 2026-12-18 on the owner's go-ahead: the Stonecutter facts it needs are confirmed and in
  `design/filter-core.md`. `8a6ebbc` 3.1 the core's own setup (`FilterCore`) and ordered registries (pages, guide,
  settings, tick work keep their order whichever mod registers first; `KindRules` creation shares `rebuildAll`'s
  lock); `660d6fb` 3.2 `KeyboardInputMixin` in the core's own `filtercore.mixins.json`; `ad40b25` 3.3 the core's
  tests import nothing from `particlefilter` (`filtercore.TestKinds`). Verified at `ad40b25`: 270 unit tests on both
  versions; `runClientTest` 29 of 29 on both at `660d6fb` (3.3 changed only unit tests).

## Open questions for the owner
- Push `feature/filter-core` (repo is public)? Not yet: the owner said on 2026-12-18, when starting step 3, "Branch is
  unpushed: the repo is public; ask me before pushing." Ask when step 3 is done.

## In progress
Step 3.4, the split itself: `src/` moves into the Stonecutter branches `core/src/` and `particle/src/`; both branches
share the root `build.<loader>.gradle.kts` (`sc.node.branch.id` tells them apart); per-mod `mod.id`/`mod.version` in
`[core]` / `[particle]` tables of `stonecutter.properties.toml`; the core gets its own `@Mod` entry points (the loader
glue: ticks, keys, commands, outlines, Config) and `mods.toml`; Particle Filter's requires `filtercore` (ordering
AFTER); the particle node's runs load core main + particle main (+ pftest), Forge runs name both mixin configs.
Then 3.5, `filtercore.json` migration, test first. The old untracked `benchmarks/` leftovers are not ours, leave them.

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
