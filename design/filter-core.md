# Filter Core: what to separate, and in what order

Design for splitting Particle Filter into a shared core mod and filter mods built on it. Written by Claude
(Claude Code) on 2026-12-18 from the owner's decisions below; update it as steps land.

> Names: on 2026-12-21 `PfConfig` became `CoreConfig`, `PfScreen` `BaseScreen` and `ParticleFilterScreen`
> `FilterMenuScreen`, and the core's logger "Particle Filter" became "Filter Core". This document keeps the names
> of its time.

## Context
Particle Filter 1.3.0 shipped on 2026-12-17. The owner wants one shared base for a family of filter mods
(Particle Filter, Render Filter, later Sound Filter and Light Filter). Render Filter's prototype (a private repo
for now) is parked until the core can carry it. Today everything is particle-only: `Zone.particles`, `FilterRules`, the menu,
the scan. muad-yasin's outside review of 1.3.0 (not in the repo; its "Core with modules" through "Build tooling"
sections) is the reference. None of its seams has been built yet: `PfConfig` still calls `FilterRules`, `render` imports `gui`, and the
root class knows every feature.

**Owner's decisions (2026-12-18):**
- **Filter Core is its own CurseForge project and jar.** Every filter mod declares it as a required dependency.
- **One repo.** Core, Particle Filter and Render Filter all live in `particle-filter`, built and released from it.
  Render Filter's code becomes public once it moves in.
- **Shared zones and one menu.** A zone can hold entries of every kind. Each installed filter adds its own pages, its
  own section in the zone editor and its own settings.
- **Render Filter is the second module.** It proves the core before anything is released. Sound Filter comes after.

## What goes where

### Filter Core (`filtercore`, both versions): everything that doesn't know what is being filtered
| Part | Comes from | Change |
|---|---|---|
| World identity + change event | `FilterRules.currentWorld/tick`, `oldSingleplayerKey` | Own class (`WorldKey`). Fires "world changed" and "dimension changed" in today's tick order (review refactor 1). |
| Zones | `config/Zone` | Box, name, color, world: unchanged. Entries become per kind: `kind → {on, off}`. Edits go through config methods, with an "edited by hand" event. |
| Config + saving | `PfConfig` (load, atomic save, ACL copy, flush/unsaved/batch, `Window`, mode) | `CoreConfig` with change listeners (refactor 2), one section per module, unknown members kept on save, `IntSetting(min, max, default)` (refactor 9) |
| Active rules + Show All | `FilterMode`, `FilterRules.showAll` | Shared by every kind |
| Entry patterns | `ParticlePattern` grammar (`id`, `mod:*`, `*`, `@block`, `#tag`, `TagCheck`) | Generic `EntryPattern`. Each kind says whether it takes a `@block` part (particles and sounds do; render doesn't). |
| Compiled rules | `FilterRules.Rules/ZoneBox/Snapshot`, `compile` | Generic per-kind snapshot (`KindRules`), rebuilt on config/world change. Each kind gets its own volatile snapshot for its hot path. |
| Scan engine | `ZoneFit`, `Regroup`, `SpawnRecorder`, `ResultTree`, `FittedZones` (Here) | Already game-free or nearly. They work on (key, position) events from any kind. The kind supplies its folder labels. |
| Zone outlines | `render/ZoneRenderer`, zone palette from `Theme` | No `gui` import. Palette and `mix` move beside `Zone`, with a test that palette size = `COLOR_COUNT`. One outline value. A menu-open check the gui registers (refactors 6–7). |
| UI toolkit | `gui/widget/*`, `Theme`, generic half of `PfScreen` | As is |
| Menu shell + shared pages | `ParticleFilterScreen`, `ZonesPage`, `ZoneEditScreen`, `HiddenPage`, `SettingsScreen`, `GuideScreen`, `MenuWalking` + `KeyboardInputMixin` | `Tab` enum → page registry. Hidden page and zone editor group entries by kind. Settings rows and guide sections come from registries. |
| Registries / API | `ParticleFilter` keys, tick order, commands | `filtercore.api`: `FilterModule` gives kinds, pages, settings, keys, tick actions, commands, guide sections. Modules register through a static, thread-safe registry; the core reads it lazily or at load complete, never in its own client setup (see the facts below). |
| Loader glue | `loader/NeoForgeEntry`, `ForgeEntry`, `ModNames`, `targetedBlock()` | Core's entry points; `ModNames` behind a lookup the loader installs (edge 5) |

### Particle Filter (`particlefilter`, both versions): the particle kind
- `ParticleEngineMixin` (spawn, destroy and crack hooks), `ParticleKey` (`particle@block` keys), the particle
  `FilterKind` and its hot-path checks (`isParticleHidden`, `hidesEverythingFrom`).
- `ParticleScan` (spawn recording) and the particle parts of `ScanPage`: Here, Zone options, scan radius and seconds.
- Toggle block key, Scan key, `/particles` (opens the shared menu on its pages), the particle lang keys, and the
  particle settings (scan seconds/radius, source distance, max zones, merge %).

### Render Filter (`renderfilter`, 1.21.1 NeoForge only, needs Flywheel): render kinds
- Two kinds: block entity types and entity types (patterns `id`, `ns:*`, `*`, no `@block`).
- `FlywheelHook`, the dispatcher mixins, and the profiler as its scan (sources are BE/entity positions, so Here
  works). `/renderfilter test` and the bench stay as dev tools.
- From the private repo, only the mod code, the bench and the findings move in. `results/`, `world-copy/` and the
  Prism driver stay private.

### Compatibility kept for players
- Mod id `particlefilter`, `/particles` and keybind names stay. Core keys keep their `key.particlefilter.*` names, so
  existing binds in `options.txt` survive.
- The core's own file is `config/filtercore.json`. On its first start it reads zones, mode and window from
  `particlefilter.json` and leaves that file untouched, so going back to 1.3.0 still works (zones made after the move
  aren't carried back).

## Order of work
Each step keeps behaviour, or is a test-first fix. GUI steps get the CLAUDE.md pixel compare. Mixin steps get
`runClientTest` on both versions. Work on a branch (`feature/filter-core`). Pushing the branch waits for the owner's OK.

**0. Design doc + lookups (no code).** This file, plus the build and release facts below, looked up from the
tools' sources rather than guessed.

**1. Cut the package edges, one jar** (review "Order of work" steps 3–11). Done: 1.1 `d013455`, 1.2 `351ab64`, 1.3 `100c6ef`, 1.4 `b83317b`, 1.5 `c8fb400`, 1.6 `834eafd`.
1. World seam (`WorldKey`) and world-change event; `onClientTick` reacts to it in today's order.
2. Config change listeners; `PfConfig` stops calling `FilterRules.rebuild()`; the tag supplier is passed in.
3. Palette and `mix` out of `gui`; a menu-open check instead of `instanceof PfScreen`; one outline value.
4. `targetedBlock()` helper and local loggers (edges 3–4); the `ModNames` lookup (edge 5).
5. Spawn-observer hook: the mixin calls registered observers, not `ParticleScan` (edge 6).
6. Registries for keys, tick actions, commands, pages (`Tab` → registry), settings rows, guide sections.

**2. Make the data kind-aware, still one jar, particle as the only kind:**
- `FilterKind` + `EntryPattern` + per-kind compiled rules. `FilterRules` becomes the particle kind's facade. Done:
  2.1 `62b3394` (`api/FilterKind`, `filter/EntryPattern`, `ParticlePattern` as the particle facade), 2.3 `2967a11`
  (`filter/KindRules`).
- `Zone` entries per kind. Test first that a 1.3.0 file loads the same and saves its particle entries readably. Done:
  2.2 `7e0f6ff`. Particle entries stay in 1.3.0's own fields (`hiddenParticles`, a zone's `particles`...), other kinds
  go under `everywhere` and a zone's `entries` (`kind → {on, off}`), left out while empty; a 1.3.0 file is saved again
  byte for byte. Step 3's `filtercore.json` can store every kind the same way and read 1.3.0's fields once.
- Config sections, with unknown members kept (tests: a 1.2.0 and a 1.3.0 file read the same; an unknown member
  survives a load and a save). Done: 2.4 `78c448c`. `PfConfig.section(id, type, flat)`; the scan
  settings are Particle Filter's section (`scan/ScanSettings`), flat so 1.3.0 still reads them. In step 3 the core's
  `filtercore.json` can hold each module's section as an object under its id.
- Packages renamed into `filtercore.*` and `particlefilter.*`, with `filtercore.api` as the only package a module
  imports. Lang keys split by mod. Hidden page and zone editor group by kind; with one kind they look identical
  (pixel compare). Done: 2.5 `344595d` (grouping: `api/KindMenu`, `ModuleRegistries.KINDS`, `gui/KindGroups`; a
  kind's name shows above its entries only with more than one kind; `PfConfig.zoneEditedByHand` replaces the zone
  editor's call into the scan), 2.6 `605548b` (packages; core code imports nothing from `particlefilter`), 2.7
  `d836ef9` (lang files per mod: `filtercore.*` and `particlefilter.*`, keybind names kept). Pixel compare: 11 scenes identical on both versions at each of 2.5 and 2.7.
  Left for later, on purpose: modules may still import any `filtercore` package, not only `filtercore.api`; the API
  is frozen in step 4, once Render Filter shows what it needs. `Regroup`, `ResultTree`, `FittedZones` and
  `ScanPage` stay on the particle side for now (they read `ParticleKey`, `ParticlePattern` and `ScanSettings`);
  making them kind-generic is step 4's job, when Render Filter needs Here. Some core text still says "particles"
  (`filtercore.title` "Particle Filter", `hidden.empty.body`, the guide's core sections, the walking setting's
  description); rewording it is for when a second kind ships.

**3. Split the build into two jars:**
- Stonecutter branches `core` and `particle` (per the review's tooling table: branches, not new trees).
- Each mod has its own `mods.toml` (Particle Filter requires `filtercore`), its own mixin config, and a refmap on
  Forge (mixins compiled by the Forge project).
- Dev runs and `runClientTest` load both mods. `buildAndCollect` collects both jars. CI builds both.
- `filtercore.json` migration, test first.
- The owner checks both jars in ATM10.

Done 2026-12-18; the owner played with both jars in ATM10 the same day ("looks fine"), and without the core
Particle Filter refuses to start on both loaders, naming `filtercore` (`design/filter-core-history.md`). 3.1 `8a6ebbc` the core's own setup (`FilterCore`) and ordered
registries, 3.2 `660d6fb` the core's own mixin config, 3.3 `ad40b25` core tests without Particle Filter's classes,
3.4 `c29e8e2` the split (branches `core` and `particle`, one shared build script per loader, each mod its own jar,
`mods.toml`, mixin config and refmap, version under `[core]` / `[particle]`; the core starts at 1.0.0), 3.5 `577fae7`
`filtercore.json`. Decisions taken on the way, open to the owner:
- Registry entries carry an order (`ModuleRegistries.FIRST` / `CORE`), since Forge builds the mods in parallel and
  add order is no longer fixed. Scan stays first at 0; Particle Filter's Keys guide section comes after the core's.
- `filtercore.json` keeps the 1.3.0-shaped format (particle entries in their own fields, Particle Filter's settings
  flat), so one writer and the golden tests serve both files. Storing every kind alike and sections as objects under
  their id remains possible later, with a format change.
- Release tooling is unchanged except that CI's tag check and the CurseForge script read Particle Filter's version
  from `[particle]`; per-mod releases are step 5. Don't tag a release from this branch before then: it would publish a
  Particle Filter that needs a Filter Core nobody can download.

**4. Render Filter as a module:**
- Its own branch, 1.21.1-neoforge only. Port `RenderRules` onto the two render kinds, so rules persist and show in
  the menu and zone editor instead of debug commands.
- Profiler page + Here. Re-run the bench (`runBench -Ponly=check,mixed`) and the world-copy test.
- Re-check Create/Flywheel/Mekanism versions first. Fix in the core whatever doesn't fit, before freezing the API.

Under way since 2026-12-18:
- Versions re-checked (2026-12-18): Create 6.0.10 is still the newest release (6.0.11 exists only as CI builds on
  Maven, without a slim jar); Mekanism 10.7.19.85 and Registrate +67 are the newest; Ponder 1.0.92 and Flywheel 1.0.7
  are on Maven but only Create 6.0.11 asks for them. Sodium 0.8.15 (needs NeoForge 21.1.262 and Iris 1.8.13+) and
  NeoForge 21.1.268 are newer, but the owner's ATM10 To the Sky runs NeoForge 21.1.250, Sodium 0.6.13 and Iris 1.8.12,
  which the build keeps, so the bench matches the pack. Create's addon guide moved to
  `wiki.createmod.net/developers/depend-on-create/neoforge-1.21.1` and still gives the pinned versions.
- 4.1 `ecee305`: branch `render` (1.21.1-neoforge only) with the proof of concept's mod and bench as they were
  (from the private repo at `6fe5c15`); the shared NeoForge script tells the branches apart (`isRender`), run folders
  `run/render-1.21.1-neoforge[-bench]`. The mod compiles against Flywheel's API only; dev runs and the bench load
  Create, the bench also Mekanism. `runBench -Ponly=check` 17 of 17 with the core loaded.
- 4.2 `92923ff`: kinds `block_entity` and `entity` (no source part), listed by the menu; rules from the saved config,
  resolved against the registries (`filtercore.filter.ResolvedRules`, new in the core) whenever the core's snapshot
  changes. The bench and `/renderfilter` keep in-memory test rules that replace the saved ones until
  `/renderfilter saved` (`RenderFilter.useSavedRules`), so they never write to the config. Bench check 25 of 25 (8 new:
  a saved zone hides wheels on both paths, Active rules, delete), mixed 132 of 132.

Decisions taken in step 4, open to the owner:
- No bare `*` entry for players yet. The core's grammar refuses it ("would hide everything of the kind", pinned by
  `EntryPatternTest`), and hiding every entity everywhere would hide mobs. The test rules still take `*`. Allowing it
  for render kinds, at least in zones (the A/B "hide everything within 64 blocks" saved a large share of the frame in the owner's base),
  is the owner's call.
- No Hidden page box for the render kinds yet: four buttons beside the box may not fit at 500 px. Their entries come
  from the profiler page (next).
- The render kinds are named "Block entities" and "Entities" in the menu; a block entity type reads as the block with
  the same id ("Water Wheel"), an entity type by its game name.
- The findings (`FINDINGS.md`, `FINDINGS-2.md`) stay in the private repo for now (owner, 2026-12-18: "for 3 we'll
  keep it local for now"). They describe the owner's base and cite raw files that stay private (`results/`).

Next in step 4:
- 4.3 One Scan page for every kind (owner, 2026-12-18, "2C": no separate Render page; one Scan button measures
  particles, block entities and entities together). Render Filter can be installed without Particle Filter, so the
  page moves to the core and each module adds what it scans. In stages, each tested and committed:
  - a. The Scan page moves to the core, still showing particles only. `filtercore.api.Scanner`: one kind's part of a
    scan (start, record, finish, its results, its folders, row names, dot colors, tooltips, its nouns for the page's
    texts), added to `ModuleRegistries.SCANNERS`. `filtercore.scan`: `Scan` (timer, target, radius, generation,
    Here's zone choice: today's `ParticleScan` without the particles), `ScanResult`, `ResultTree` (structure and
    switch states; each kind builds its own folders), `FittedZones` and `Regroup` keyed by kind and entry,
    `ScanSettings` (the same flat members in the file, so 1.3.0 still reads them). Particle Filter keeps
    `ParticleScanner` (recording spawns, its folders and names). The shared texts move to `filtercore.scan.*`, with
    the kinds' nouns filled in. With Particle Filter alone the page must look the same: pixel compare before and
    after, unit tests, `runClientTest` on both versions.
  - b. A bare `*` for block entities, in zones only (owner, "1B"): `FilterKind` says whether a kind takes it; never
    Everywhere (a hand-edited Everywhere `*` is ignored); particles and entities still refuse it. Unit tests.
  - c. Render Filter's scanners: while a scan runs, for each block entity and entity type within the radius, the
    renderer's CPU time, where each object was drawn (per block, for Here's zones) and which the rules hid;
    Flywheel-drawn types listed by count (their cost can't be timed per type). Folders: Block entities (its row hides
    `*` with a Here switch only), Entities, then mod, then type. Costs read as "at least" (the profiler undercounts
    about 2x in the pack). With more than one kind in the results, each kind gets a heading, as `KindGroups` does. A
    bench check for a scan.
  - Done: a `321321e` (15 scenes pixel-identical, 4 of them new Scan-page scenes; tests and `runClientTest` on both
    versions), b `3711ec3`, c (`RenderScanner` per kind, fed by `RenderScan` from the profiler's hooks). As built in c:
    the scan lists every object within the radius, not only those drawn while it ran (out of view or Flywheel-drawn:
    counted when it ends, untimed), so Here's zones cover the whole area whichever way the player looked; the Block
    entities heading shows even when it is the only kind, since its Here switch is the only way to hide `*`; a row with
    nothing timed has no bar. Bench: `check` gained the scan checks (31 pass), `mixed` 132 pass. Still to reword for
    two kinds: `filtercore.title` ("Particle Filter" in the sidebar with Render Filter alone) and the rest listed in
    step 2.
  - d. A guide section for render rows, CLAUDE.md, then 4.4. Done: `renderfilter.guide.scan`, first in the guide
    (default order, like Particle Filter's); the bench screenshots the Scan page and the guide after its first scan.
- 4.4 re-run `runBench -Ponly=check,mixed,mixedperf`, with and without shaders, and the world-copy test (the
  driver stays in the private repo; it has to build against this jar). Done 2026-12-19: bench 163 of 163 without
  shaders, 110 of 110 with (`-Pshaders=true -Pside=3`); the world-copy test ran with the module's three jars (the
  driver jar reused: `AutoTest`'s API is unchanged). No regression against the proof of concept: same top types, same
  savings pattern. Frame-time numbers stay in the private repo with the other findings.
- Freeze but keep visible (owner, 2026-12-19): besides hiding, a type can be frozen, drawn once and the copy reused,
  so chests and whole machines stay visible without their animations. Stopping the animation alone saves almost
  nothing (private repo's findings: the cost is redrawing every frame). Owner: "prototype freezing first, then we'll
  see about 4.5". Prototype done 2026-12-19 (`RenderFreeze`, test rules only; numbers in the private repo's
  `FINDINGS-2.md`, "Frozen but visible, prototype"):
  - Writing a recording into the frame's buffers again saves nothing (slower than Create's own renderer under
    shaders). Uploading it once per render type and drawing it from the GPU after the block entities works, with and
    without shaders (Iris's shadow pass included): in the bench it saves nearly what hiding saves; in the owner's base
    it saves as much as hiding for few heavy objects (Create's large water wheels) and about half or less for many
    small ones (cables, pipes), where each object is still its own draw call.
  - Done next (owner: "yes keep going with freezing"): a chunk section's frozen copies merged into one buffer per
    render type and drawn once per pass, and a fast path for unchanged objects. Cables now save as much frozen as
    hidden at one of the owner's two spots; at the other (near the furnaces) still clearly less, likely objects whose
    recording was empty and so are left to their renderer (open, see the private findings).
  - Freezing in the saved rules and the menu: done 2026-12-19, owner's option A (Hide or Freeze per rule). Frozen
    rules are a kind of their own, `frozen_block_entity`, saved, listed and compiled like any kind's, so the config
    format and zones needed no change. The core's new API: `Scanner.modes()` lists `RuleMode`s (a kind, a button
    label and tooltip); the Scan page's rows get a button cycling them (`Scan.ruleKind`: the mode whose rules cover
    the row, else the one picked for it, else the first; `Scan.cycleMode` moves the row's own entries, everywhere and
    in the zones around it, and the latest scan's fitted zones follow), and the Hidden page and zone editor one per
    entry (`Scan.moveEverywhere`, `moveInZone`). Block entities freeze by default (owner: a chest must not vanish
    unless Hide is picked); entities only hide. With Flywheel on, freezing changes nothing for the types Flywheel
    draws (they are drawn without their renderer, and cheaply).
  - Found on the way: re-record only on real changes (light patched in place at most every 2 s, since a light source
    switching in the owner's base made cables re-record thousands of times; server data only if it changed, as Create
    resends unchanged data). Limits: block entities only; Flywheel-drawn types keep animating; no breaking cracks
    on a frozen object; recordings stay in memory after upload.
- 4.5 freeze `filtercore.api`: modules import only it; move what Render Filter and Particle Filter use there. Done
  2026-12-19 (owner: "go ahead with 4.5"). What the modules used outside the API, and where it went:
  - Moved into the API as they were (contract types, game-free): `EntryPattern` (the entry grammar), `ScanResult`
    (now also holds `MAX_BLOCKS`), `ResolvedRules`.
  - Behind API types, so the core's side can change: `Rules` (a kind's compiled rules, `Rules.of(kind)`, its
    `Compiled` snapshot with `resolve`; `KindRules` and `KindRules.Snapshot` implement them) and `Core` (key category,
    `/filter`, scan-and-open, the Config screen, the targeted block, Everywhere entries, Active rules, mod names, dot
    colors, what hid a scan row). `Scanner.measure` takes a count and weight instead of a `ResultTree.Node`.
  - Moved out of the core: `SpawnRecorder`, Particle Filter's spawn recording (only it used it).
  - Dropped: `FilterRules`' unused pass-throughs (Show All, rebuild, tags, compile, entryMatches).
  - Not done: a module can't add its own menu page yet (`MenuPage` makes the core's `Page`, a gui class); the design's
    `FilterModule` interface became `ModuleRegistries`, which modules add to directly.
  - Checked: `checkCoreApi` (gradle/core-api-check.gradle.kts, run by `check`) fails the build when a filter mod's own
    code names a core class outside `filtercore.api`; tests and the test mods are exempt.

**5. Release tooling, then release Particle Filter on the core** (Render Filter's own release is a later decision):
- Per-mod versions, changelogs and tags (`filtercore-v1.0.0`, `particlefilter-v…`).
- `release.yml` and `publish-curseforge.sh` handle several CurseForge projects and declare the core relation.
- The `release` skill is updated.
- README, mod metadata and website get the AI disclosure for each mod. Broad wording stays.
- **Owner:** create the Filter Core CurseForge project and give its id.
- Tooling done 2026-12-19 (owner: "go ahead with step 5, then fix the CI and CurseForge script"): `scripts/mods.sh`
  (per mod: changelog, builds, CurseForge project and slug, required mods, credit line), tags `<mod>-v<version>`,
  `release.yml` releasing one mod per tag (only its jars; Particle Filter alone marked latest), notes from
  `scripts/release-notes.sh` (with "Requires Filter Core X or newer"), `publish-curseforge.sh <mod>` declaring
  `requiredDependency` relations, the `release` skill per mod, `core/CHANGELOG.md`. Checked locally: the tag step on
  good and bad tags, the jar selection on a copy of the build output, notes for both mods, dry runs against the
  CurseForge API. Not run for real until a tag is pushed. Drafts waiting for the owner's OK: Filter Core 1.0.0 and
  Particle Filter 1.4.0 changelog sections; `~/Work/notes/filtercore-curseforge.md` (the project's page text).

## Critical files
`src/main/java/particlefilter/{ParticleFilter, config/PfConfig, config/Zone, filter/FilterRules, filter/ParticlePattern,
mixin/ParticleEngineMixin, render/ZoneRenderer, gui/ParticleFilterScreen, gui/PfScreen, gui/page/*, scan/*}`,
`settings.gradle.kts`, `stonecutter.gradle.kts`, `stonecutter.properties.toml`, `build.*.gradle.kts`,
`src/main/resources/META-INF/mods.toml`, `.github/workflows/*`, `scripts/publish-curseforge.sh`,
`.claude/skills/release/`; Render Filter: its prototype's `renderfilter/*` classes.

## Verification
- Every step: `mise exec -- ./gradlew build` (unit tests on both versions) and `runClientTest` on both versions.
- New seams get unit tests first (world events, listeners, palette size, kind-aware zones, config round-trips with old
  files and unknown members).
- GUI refactors: pixel compare before and after, on the same deterministic setup.
- After step 3: both jars in a fresh dev client and in the owner's ATM10 (owner). Remove the core jar and check the
  loader names the missing dependency.
- After step 4: render bench checks pass; a zone holding particle and render entries hides both; the menu works at
  500 × 250.

## Build and release facts (step 0)
These come from the tools' sources, read on 2026-12-18. Items marked unconfirmed still need checking.

**Stonecutter 0.9.8 branches**
- One tree can hold several branches, declared in `settings.gradle.kts`:
  `create(rootProject) { branch("core") { … }; branch("render") { versions("1.21.1-neoforge" to "1.21.1").buildscript(…) } }`.
- `branch("x")` with no lambda copies the root's versions.
- Each branch is the project `:<branch>`. Its source is in `<branch>/src/` and its version nodes in
  `<branch>/versions/<ver>/`, so step 3 moves `src/` into `core/src/` and `particle/src/`.
- A branch root must not apply `java` or `base`.
- The tree has one active version. A branch without it (`render` while `1.20.1-forge` is active) stays inactive.
- `stonecutter parameters {}` applies to every node of every branch.
- A build script reaches the same version in another branch with `sc.node.sibling("core")`.
- Confirmed on 2026-12-18 (step 3), in the 0.9.8 source (commit `73632f32`) and a scratch build with 0.9.8:
  - A tree may have only named branches and no root versions: `create(rootProject) { branch("core") { version(…) };
    branch("particle") { version(…) } }`. Inside a branch call the branch's own `version`; a helper function defined
    outside the branch lambda binds to the tree's and leaves the branch empty ("Branch 'core' has no registered nodes").
  - A node's build script is looked up from its branch folder (`<branch>/<script>`), so both branches share the root's
    `build.<loader>.gradle.kts` with `.buildscript("../build.<loader>.gradle.kts")`. A script tells the branches apart
    with `sc.node.branch.id`.
  - `stonecutter.properties.toml` at the root is shared by every node. Each node is tagged with its branch id and its
    project name, so a `[core]` or `[particle]` table applies only to that branch's nodes; other nodes see it with the
    prefix (`core.mod.version` in Particle Filter's nodes). The most specific value wins.
  - `sc.node.sibling("core")` gives the core's node of the same version.
  - "Set active project to …" and "Reset active project" rewrite the `//?` comments in every branch's `src/`.
- Sources: [TreeBuilderImpl](https://codeberg.org/stonecutter/stonecutter/src/commit/73632f3266a1e81683dedb4a52168ec53c583442/stonecutter/src/main/kotlin/dev/kikugie/stonecutter/settings/tree/TreeBuilderImpl.kt)
  and the [project model docs](https://codeberg.org/stonecutter/docs/src/commit/b7c0f09642e7b2bb4662f1c81835da01c85caddc/docs/docs/wiki/v2/reference/gradle-api/project-model.md).

**ModDevGradle (both plugins)**
- A dev run loads another project's mod with
  `mods { register("filtercore") { sourceSet(project(":core:X").sourceSets.main.get()) } }`, after
  `evaluationDependsOn(":core:X")`.
- The add-on compiles with `implementation(project(":core:X"))`.
- Legacyforge picks the core's named (Mojang-mapped) classes for project dependencies. Only `jarJar` gets the
  reobfuscated jar.
- Mixins are set up per project. Each mod with mixins needs its own annotation processor, refmap and
  `mixin { config(…) }`. Forge dev runs need one `--mixin.config` per config, the core's included.
- The `gametest` source set carries over: list core main, add-on main and add-on gametest in `mods {}`.
- Sources: [MDG test project](https://github.com/neoforged/ModDevGradle/blob/904903d91679cceb4cadd7481716049154fd704c/testproject/build.gradle)
  and `LegacyForgeModDevPlugin.java` (lines 221–250) at the same commit.

**CurseForge relations**
- Add-on uploads add `"relations": {"projects": [{"slug": "<core-slug>", "type": "requiredDependency"}]}` to the
  metadata.
- An unknown slug fails the upload (error 1018), so the core's CurseForge project must exist before the first add-on
  upload.
- Unconfirmed: whether the core project must also be approved first.
- Sources: [upload API](https://support.curseforge.com/en/support/solutions/articles/9000197321-curseforge-upload-api)
  and [mc-publish errors](https://github.com/Kir-Antipov/mc-publish/blob/c23376546a97f5ba7984e94445da359459b14419/src/platforms/curseforge/curseforge-error.ts).

**Registering modules**
- Forge 47 runs each loading stage for all mods at once, whatever the `ordering`.
- NeoForge 21.1 makes a mod's construct and setup wait for the mods it declares `ordering = "AFTER"`. The core
  never waits for its add-ons.
- So add-ons register through the core's static, thread-safe registry, from their constructor or client setup. The
  core reads the registry lazily or at load complete, never during its own client setup.
- `ServiceLoader.load(FMLLoader.getGameLayer(), …)` also works on both loaders (`META-INF/services` becomes module
  `provides`). It is unconfirmed in MDG folder-based dev runs.
- IMC is the weakest option: its payloads are untyped and it arrives after client setup.
- Sources: FML 4.0.44 `ModLoader.dispatchParallelTask`, Forge `fmlcore` 47.4.28 `ModList.futureVisitor`,
  securejarhandler `SimpleJarMetadata`.
