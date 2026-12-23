# Filter Core: handoff

Written by Claude (Claude Code), 2026-12-18 (updated the same day after step 3, after steps 4.1–4.2, and on
2026-12-19 after step 4.3). Read the repo's `CLAUDE.md` first, then `design/filter-core.md` (the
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
- Step 3's missing-core check (Particle Filter without Filter Core must refuse to start and name it) is Claude's
  to test, not the owner's (owner, after their ATM10 check).
- Render Filter's findings (`FINDINGS.md`, `FINDINGS-2.md`) stay in the private repo for now ("for 3 we'll keep it
  local for now").
- A bare `*` entry: allowed for block entities, in zones only (owner chose "1B": hides every block entity in a zone;
  entities keep per-type and `mod:*` entries only, so no invisible mobs; never everywhere; particles still refuse it).
- Render Filter must also be able to freeze, not only hide (owner, 2026-12-19, after the plan recap): "it is not
  really acceptable for a chest to disappear completely, but it would be fine for it to just no longer have an
  opening or closing animation"; whole machines are block entities too (most of Oritech's). This is the private
  repo's "step 2, frozen but visible". Its tests found that stopping the animation alone saves almost nothing (the
  cost is redrawing every frame), so freezing means drawing once and reusing the copy; untested, Iris is the risk.
  When in the plan: owner, 2026-12-19, "prototype freezing first, then we'll see about 4.5"; prototype done.
- The Render page is part of the Scan page (owner chose "2C"): one Scan button measures particles, block entities and
  entities together, and the results list them with the same Everywhere and Here switches.

## Done (on branch `feature/filter-core`, merged into main 2026-12-21; the branch is deleted)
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
- Step 3, two jars (2026-12-18, on the owner's go-ahead): `8a6ebbc` 3.1 the core's own
  setup (`FilterCore`) and ordered registries; `660d6fb` 3.2 the core's own `filtercore.mixins.json`; `ad40b25` 3.3
  core tests without Particle Filter's classes (`filtercore.TestKinds`); `c29e8e2` 3.4 the split into Stonecutter
  branches `core/` and `particle/`, each mod its own jar (Filter Core 1.0.0, Particle Filter 1.3.0, which requires
  it); `577fae7` 3.5 `config/filtercore.json`, read once from `particlefilter.json`, which is never written again.
  Decisions taken on the way are listed under step 3 in `design/filter-core.md`.
- Verified at `577fae7`: 205 core + 70 Particle Filter unit tests on both versions, `runClientTest` 30 of 30 on
  both, `build buildAndCollect` makes all four jars. No pixel compare in step 3: no drawing code changed, and an
  in-game test pins the order of pages, settings and guide sections.
- Owner's check, 2026-12-18: `mc-deploy pf` installed both dev jars (`-dev-88b5a75`) in ATM10SKY (the 1.3.0 release
  jar is backed up in `~/Documents/curseforge/minecraft/mod-backups/All the Mods 10: To the Sky   ATM10SKY/2026-12-18_172914/`);
  the owner played a few minutes: "it looks fine". They're still installed.
- Missing-core check, 2026-12-18 (Claude): Particle Filter without Filter Core refuses to start on both loaders,
  with the loader's error screen "Mod particlefilter requires filtercore 1.0.0 or above / Currently, filtercore is not
  installed". No `mods.toml` change needed. How it was run: `design/filter-core-history.md`.
- Step 4 so far (2026-12-18): versions re-checked, nothing changed (they match the owner's pack); `ecee305` 4.1 branch
  `render` with the proof of concept moved in; `92923ff` 4.2 the render kinds on the core's saved rules
  (`ResolvedRules`), with the bench's test rules kept apart from the config. Verified at `92923ff`: bench check 25 of
  25 and mixed 132 of 132, unit tests 210 core + 70 Particle Filter per version, runClientTest 30 of 30 on both.
  Details and the decisions taken: `design/filter-core.md`, step 4.
- Step 4.3, one Scan page for every kind (2026-12-18/19, on the owner's "1B 2C"): `321321e` a. the page in the core
  with a `Scanner` per kind (pixel-identical with particles alone), `3711ec3` b. a bare `*` for block entities in
  zones only, `29cb632` c. Render Filter's scanners (block entity and entity rows by renderer time; the Block
  entities heading's Here hides `*`), then d. the guide section and notes. Verified: unit tests 252 core + 35
  Particle Filter per version, runClientTest 30 of 30 on both, bench check 31 of 31 and mixed 132 of 132. Details:
  `design/filter-core-history.md`.
- Step 4.4 (2026-12-19, owner's go-ahead): bench `check,mixed,mixedperf` 163 of 163, with shaders 110 of 110; the
  world-copy test with the module's jars showed no regression (numbers in the private repo). The Prism copy
  `ATM10SKY-rftest` now runs the module's jars (old ones in its `minecraft/mods-backup-2026-12-19/`).
- Outside the repo: `mc-deploy` (toolbox `1696007`) installs both jars when the repo has `core/src`.

## Open questions for the owner
- (Resolved 2026-12-19) ATM10SKY's duplicate 1.3.0 release jar: the CurseForge app kept restoring the mod it
  managed after `mc-deploy`; the owner removed Particle Filter from the instance in the app, and the mods folder now
  holds only the dev jars (checked). `mc-deploy pf` also installs Render Filter now (toolbox `63f0d1c`).


## In progress
Nothing. The old untracked `benchmarks/` leftovers are not ours, leave them.

Unreleased fixes on main from the 2026-12-21 code review (`~/Work/notes/particle-filter-code-review-2026-12-21.md`),
all in Filter Core, written up for players under `## Unreleased` in `core/CHANGELOG.md` (the release skill renames it to the version): `d886182` config saves retry while the file is held
open and tell the player once if they keep failing; `b8253ec` "#tag" rules follow `/reload` and re-sent tags;
`89aa87c` a scan ending no longer rebuilds the Scan page under a number box being typed in, and the hovered row's
zones are no longer worked out every frame. Verified: unit tests on both versions, `runClientTest` 33 of 33 on both
(two new in-game tests, each failing without its fix), `build`.

An outside review the owner ran the same day (19 claims) was checked against the code and the game's sources; the
10 real ones were fixed or judged not worth it (list and reasons in the review notes, "Outside review"):
`45c5183` the old zone key is looked up only when the world changes (finding 6); `25b48a9` walking in the menu no
longer cancels the movement tick, and the particle hook's flags live in `SpawnContext`, cleared every tick (finding 7);
`2a37ff2` Render Filter frees frozen copies on world unload and has a Config button; `65facff` docs, with player
lines under `## Unreleased` in both changelogs. Verified: `build`, `runClientTest` 35 of 35 on both versions, Render
Filter's `runBench -Ponly=check` all passed; the new tests and bench checks each fail without their fix. Left on
purpose: saving off the main thread and the particle hot path's allocations (measure first), Render Filter's per-frame
allocations in freezing and scanning (small, before its release).

Then, owner: "fix whatever is left that you deem worthy": findings 5 (1.20.1 hover on cut-off list controls) and 8
(drag rebuilding the screen at an edge) fixed with in-game tests, the review's dead code removed, freezing's merge loop
tidied; 37 of 37 in-game tests on both versions, bench `check` passed. Not done on purpose: async saves and
per-particle allocations (measure first).

Then (2026-12-21, owner: make the project easier for human contributors, no behaviour change): `d2fe415`
`CONTRIBUTING.md` (setup, tests, map, conventions, glossary, credits; README and CLAUDE.md point to it); `61f12fb`
renames: `PfConfig` → `CoreConfig`, `PfScreen` → `BaseScreen`, `ParticleFilterScreen` → `FilterMenuScreen`, the
core's logger "Particle Filter" → "Filter Core" (owner OK'd the one API trace: `MenuPage`'s factory type names the
menu screen, erased to `Function`, so jars are unaffected); `984c738` `CoreConfig` split into `CoreConfig` (settings
and when to save), `ConfigFile` (reading, writing, safe save), `ConfigData` (the file's shape) and `ConfigSection`
(`CoreConfig.section` → `ConfigSection.of`); `bd3fc5d` `ScanPage` split into `ScanPage`, `ScanControls` (length,
radius, Zone options) and `ScanTexts` (texts and tooltips). The ACL/permission copying on save was kept (removing it
changes behaviour). Verified at `bd3fc5d`: build with `checkCoreApi`, 254 core + 38 Particle Filter unit tests per
version, `runClientTest` 37 of 37 on both, bench `check` passed, pixel compare (19 scenes, four new tooltip scenes)
identical but for the known ±1 world shading on both versions; the intermediate commits got unit tests only.
Then the rest of the review's tidying, also behaviour-neutral: `4791990` one zone box check (`ZoneBounds.contains`,
used by `Zone`, `KindRules` and `ResolvedRules`, whose API signature is unchanged); `d4bd2fe` one press-twice Delete
helper (`gui/ConfirmDelete`) for the Zones page, Hidden page and zone editor, with a new in-game test pressing each;
`adde28b` `gui/DialogScreen`, the base of `GuideScreen` and `SettingsScreen`; `74a17ba` hand-written colours moved
into `Theme` (`SWITCH_TRACK`, `KNOB`, `SCROLL_THUMB`, `DANGER_HOVER`…, `rgb`, `TEXT_HEIGHT`) and sizes named in the
widgets and zone editor; `043680c` every compile runs `-Xlint:all -Werror` (Forge 1.20.1 leaves out deprecation,
removal and processing; the few warnings there were are fixed); `4c52e89` guides. Verified at `4c52e89`: build with
`checkCoreApi`, 258 core + 38 Particle Filter unit tests per version, `runClientTest` 38 of 38 on both, bench `check`
passed, pixel compare (26 scenes: added a hovered slider and scroll bar, Delete pressed once in three places, locked
switches) identical but for the ±1 world shading on both versions. Nothing from the 2026-12-21 review is left.

Then (2026-12-21, owner: "Let's work on render filter, start doing things prior to my testing so we can cover it all
in one go"), Render Filter readied for the owner's test, unreleased; pushed and installed in ATM10SKY the same day:
- Flywheel is optional (`mods.toml` `type = "optional"`): every Flywheel call goes through `Flywheel`, which calls
  `FlywheelHook` only when Flywheel is loaded; `javap` shows no other class names a Flywheel class. Checked: the dev
  client starts to the title screen with `-PnoFlywheel=true` (no Flywheel, no Create), no errors. Not checked in a
  world without Flywheel (every in-world path goes through `Flywheel`).
- `/renderfilter` exists only with `-Drenderfilter.dev=true` (`RenderFilter.DEV`; set by the dev runs and the bench).
  The owner's ATM10 needs that JVM argument for `/renderfilter test` / `test fly`.
- Frozen copies of nothing: an empty recording is drawn as nothing (renderer skipped, `RenderFreeze.blanks`) when its
  type has drawn into its buffers before (`DRAWS_INTO_BUFFERS`), else left to its renderer as before (Mekanism's energy
  cube draws in its own pass later). The idle-cable candidate from the private findings; the bench's mixed scene now
  has lecterns with and without a book to check it. Not yet measured in the world copy.
- Fewer per-frame allocations: scanning counts blocks as longs, freezing's draw reuses its lists.
- The Hidden page's box: one Freeze type button (block entity type id or `mod:*`, frozen everywhere; the entry's
  mode button switches it to Hide). Entities: Scan page only. With Particle Filter too, three buttons leave the box
  about 100 px at the smallest window (not seen: no run loads both filters).
- First unit tests (`render/src/test/`, 8), `render/CHANGELOG.md` drafted under `## Unreleased`, CurseForge page text
  drafted in `~/Work/notes/renderfilter-curseforge.md` (project not created).
Verified: `build` (all unit tests), bench `check` alone all 45 passed, `check,mixed,freeze` 200 passed and one fail
that is only the combination (`leaving`'s setup expects the camera at the wheel grid; passes in `check` alone).
Open for the owner: the test in ATM10; Render Filter's first version number (0.1.0 now); creating the CurseForge
project; README section and "Who did what" for Render Filter at release.

Then (2026-12-21, owner: "reality check what it says and use your judgement to fix and change what makes sense"), an
independent audit's 19 findings were checked, before the owner's ATM10 test (builds with the fixes, `-dev-9d2cdc5`, installed in
ATM10SKY). Done:
- A kind's compiled rules stay the same object while they are unchanged, and the tag answers until the tags change, so
  a particle rule or a zone's name no longer drops Render Filter's frozen copies (bench: 180 redone by four edits
  before, none now). It is in Filter Core: release a new core before or with Render Filter.
- `CoreConfig.batch` tells the rules listeners once; `Theme.rect` draws its rows together (menu draw time on both
  versions about halved, from at most 0.7 ms a frame).
- Changing an entry's mode is one move (`CoreConfig.moveEverywhere`, `moveInZone`). It fixed a bug: a switched-off group
  moved to the other mode deleted the narrower entries there that were still on.
- Mining particles a block's mod draws itself are named with the block (`addBlockHitEffects`).
- `RenderFreeze`: the replay-per-frame path (`freezeReplay`), its light logging and three copies of the operation lengths
  gone. Unused `ZoneFit.fit`/`grow` and the recorder's `typed` gone; the icon is a palette PNG, pixel for pixel the same.
Checked and left, so they needn't be raised again:
- Dev tools in Render Filter's jar: 29 KB, unreachable without the JVM argument, and `/renderfilter test` in the pack
  and the private driver use them.
- True but too small to notice: `Registry.all()` sorting, `GameWorld.update`'s path each tick, the menu's per-frame
  counts and tooltips (the whole menu now draws in under 0.3 ms), `FittedZones`' three stamps.
- Riskier than what they win: delayed saves (a crash would lose changes), typed particles marked at `createParticle`'s
  own `add` call (another mod redirecting that call would break it; the nested case only counts a particle twice in a
  scan or checks it once more by class name), the movement event instead of the core's mixin (works and is tested).
- For later: one config layout for every kind (when the format has to change anyway), Gradle's daemon and cache, a
  shared build script, splitting `RenderFreeze` into files, `ScanResult.nearest` (frozen API, unread).
Verified: `build`, `runClientTest` 41 of 41 on both versions, pixel compare identical but for the sky's shading, bench `check`
and `mixed,freeze` all passed (new check: unrelated changes keep the frozen copies).

The owner's ATM10 test, 2026-12-21:
- "When I turned shaders off, a frozen copy of the wheel remained while it continued to animate. Rejoining fixed the
  problem." Reproduced in the shader bench: Flywheel took over the wheels, but another frozen object in the same chunk
  section kept the section's old copies drawn until the 10 s sweep. Fixed: every copy is dropped on `allChanged`.
- Mekanism pipes: their pack has `opaqueTransmitters` on, so freezing them saves next to nothing there; not a test.
- 2026-12-23, with `-dev-b0f1ffc`: "All tests pass, but don't push quite yet". Asked of them: shaders off and on over a
  frozen wheel, Freeze from a scan on a type that isn't a Mekanism pipe, the Hidden page's Freeze type box, and the
  smallest window. They gave no FPS numbers. Pushed 2026-12-23 on their OK; nothing is released until they
  say so.

Pull requests #1 (firework crash, hooks after other mods', `/filter` in the description) and #2 (LAN worlds' zones kept
under their name) by SpysyWeeb, 2026-12-23: reviewed, merged into main with their commits, pushed on the owner's OK the
same day (CI passed) and answered on GitHub. #1's `@Redirect` of the flash's coloring crashed the
game at the first firework beside Sodium Extra, which redirects and requires the same call (reproduced with
`pftest/mixin/FireworkColorMixin` on both versions); replaced by `StandInParticle`. The released 1.4.0 has the firework
crash, fixed in 1.4.1. At Filter Core's release, say in `README.md`,
`docs/index.html` and the CurseForge text (known limitations: zones and server addresses) that LAN worlds go by name (done
in the repo; the CurseForge text is updated in the notes copy, for the owner to paste).
Verified: `build`, `runClientTest` 41 of 41 on both versions, and its 7 particle tests beside the real Sodium Extra 0.9.5 on
1.21.1 (without `FireworkColorMixin`, and with `mixin.reduce_resolution_on_mac=false` in `config/sodium-extra.properties`,
which clashes with the hidden test window). Not tested: Sodium Extra on 1.20.1.
LAN zones checked 2026-12-23 with two games on this laptop, host and guest, joining through the real LAN list, on both
versions: the zone is there and hides after the world is reopened on another port and the rules are read from the file
again; a zone made by typed address moves over; another world of the same host has none. With the change switched off
the second round fails (0 zones). To run it again: `git apply ~/Work/notes/particle-filter/lan-check.patch`, then
`bash ~/Work/notes/particle-filter/lan-check.sh <mc>-<loader>`; take the patch out afterwards.

Released 2026-12-23 on the owner's OK: Filter Core 1.0.1 (CurseForge files 10552790 Forge, 10552791 NeoForge; approved in
about six minutes) and then Particle Filter 1.4.1 (10552930 Forge, 10552932 NeoForge), which requires it. SHA-256s checked
against the notes. Both tagged at `8048489`. Render Filter is next to release; its core fixes are out with 1.0.1.

## Next steps
0. Freeze but keep visible: the prototype works (design/filter-core.md, step 4, "Freeze but keep visible"; numbers
   in the private repo). Owner, 2026-12-19: "yes keep going with freezing" (before `/filter` and 4.5): merge a chunk
   section's frozen copies into one buffer (for cables and pipes), then freezing in the saved rules and menu. Merging,
   a fast path, and Freeze/Hide per rule in the saved rules and menu (owner's option A) done 2026-12-19. Open: idle
   cables that record nothing still run their renderer each frame (private findings); the owner hasn't tried Freeze
   in the menu yet (bench screenshots `8b`-`8e` in `run/render-1.21.1-neoforge-bench/screenshots/`).
   Flying with freezing: the owner saw it lower FPS (2026-12-19; stutter, worst without shaders). Reproduced in the
   world copy with the new flight test (`/renderfilter test fly`, the bench's `-Ponly=fly`, the driver's `fly =`)
   and fixed the same day: distance bands re-record only when coming nearer, an unchanged re-recording keeps the old
   copy, and recording and merging get 1 ms a frame each. Now faster and smoother than nothing frozen while flying,
   with and without shaders (numbers in the private findings). Owner flew with the fix (2026-12-19): "Feels better both with and without shaders", no longer hurting FPS (their world is too busy to read a number from; the copy's numbers stand). Water wheels
   (and other Flywheel-drawn types) don't freeze without shaders, since Flywheel draws them without their renderer.
   Owner, 2026-12-19: leave it; no compatibility work for specific mods' blocks ("I want this mod to be generalized").
   The guide already says freezing saves nothing for types Flywheel draws; put the same in Render Filter's first
   release notes as a known limitation (hide those types instead).
0b. Done 2026-12-19 (not yet in a changelog: say it in the next release's notes): `/filter` instead of `/particles` opens the menu (owner, 2026-12-19: "before we freeze particle core, fold in
   switching the command that opens the gui to /filter"): the core registers it, since the menu is the core's and
   Render Filter alone needs it too. With the core texts' rewording (3 below), before 4.5. `/particles` no longer opens
   the menu: it answers with a chat message pointing to `/filter` (owner, 2026-12-19).
1. Done 2026-12-19: step 4.5, `filtercore.api` frozen (details in `design/filter-core.md`, 4.5); the build's
   `checkCoreApi` keeps the filter mods on it. Was: freeze `filtercore.api` (modules import only it; move what Render
   Filter and Particle Filter use there). Not yet looked at by the owner: the Scan page with render rows (bench screenshot `8-scan-page.png` in
   `run/render-1.21.1-neoforge-bench/screenshots/`); worth showing them, or a dev run with Create, before 4.5.
2. Done 2026-12-19 (owner chose plain "Filter" as the shared menu's name: sidebar title, key category, Open Filter Menu, Filter settings; generic wording elsewhere; Particle Filter's typing help moved to its own guide section). Was: core texts still say "particles" or "Particle Filter" (`filtercore.title` in the sidebar even with Render Filter
   alone, `hidden.empty.body`, the guide's core sections): reword before a second module ships (step 2's note).
3. Step 5: release tooling per mod done 2026-12-19 (`design/filter-core.md`, step 5). Left before releasing
   Particle Filter 1.4.0 on Filter Core 1.0.0: the Filter Core CurseForge project exists (1887664, slug `filter-core`, made
   2026-12-19, in `scripts/mods.sh`; dry runs pass; was still a preview then, so check it is approved before the first
   Particle Filter upload, which names it as a dependency); the owner OK'd the two changelog drafts (2026-12-19)
   and the project text (`~/Work/notes/filtercore-curseforge.md`); bump Particle Filter to 1.4.0 (done 2026-12-19, `f3ab46d`: build, 249 + 38 unit tests per version, runClientTest 31 of 31 on both, bench check passed; jars in ATM10SKY for the owner to play); merge into main and
   push (owner's OK: public repo); then the `release` skill, Filter Core first. Owner chose
   (2026-12-19) to release Filter Core by pushing `feature/filter-core` and the `filtercore-v1.0.0` tag without merging
   into main (CI makes its GitHub release and CurseForge upload, which starts CurseForge's review of the new project;
   main, website and README stay on 1.3.0), once they have played the 1.4.0 jars in ATM10SKY. Particle Filter 1.4.0
   (merge into main, push, `particlefilter-v1.4.0`) only after Filter Core is approved on CurseForge.
   Done 2026-12-19: branch pushed (after the history scrub), `filtercore-v1.0.0` released by CI: GitHub release
   "Filter Core 1.0.0" (not marked latest; v1.3.0 still is), jars' SHA-256 checked against the notes (and equal to the
   local build's), CurseForge files 10454048 (Forge 1.20.1) and 10454049 (NeoForge 1.21.1) uploaded to project 1887664,
   waiting for CurseForge's review. Next: once Filter Core is approved, merge into main, push, tag
   `particlefilter-v1.4.0` (the `release` skill from step 4). CI notes: GitHub warns its actions run on Node 20, now
   forced onto Node 24; bump `actions/*` and `gradle/actions` to newer majors some time.
   Filter Core approved on CurseForge 2026-12-21; then `feature/filter-core` fast-forwarded into main (pushed, Pages
   rebuilt) and `particlefilter-v1.4.0` released by CI: GitHub release marked latest, SHA-256s checked, CurseForge files
   10498785 (Forge) and 10498786 (NeoForge) uploaded with `filter-core` as a required dependency, approved and live 2026-12-21 (owner's screenshots: both
   files listed as releases, Filter Core shown as Required Dependency). The
   live CurseForge description is still 1.3.0's ("no additional mod dependencies", `/particles`): the owner pasted
   `~/Work/notes/curseforge-description.md` 2026-12-21 (checked: the live text matches it). Filter Core alone showed "Nothing found": since 2026-12-21
   on main, the Scan and Hidden pages say "No filter installed" (Scan button off), `EmptyTexts`; checked in game with
   the registries emptied by a temporary test. Not released: the owner won't make 1.0.1 just for this; it goes into
   Filter Core's next release (changelog line then: "With no filter installed, the Scan and Hidden pages now say so
   instead of showing an empty scan").

## Gotchas
- 2026-12-19's history rewrite took three measured frame times (Render Filter numbers stay in the private repo) out of
  every commit before the branch was first pushed; commit hashes in these notes are the rewritten ones. The backup
  of the old history (`filter-core-prescrub`) was deleted 2026-12-21.
- Config sections are a static registry. A test that adds one must take it out (`ConfigSection.remove`, package-
  private), or every later parse in that JVM reads it and writes its defaults (that broke the golden tests once). Keep
  section tests in `ConfigSectionTest`, apart from the golden files.
- `Zone.on(kind)` / `ConfigData.on(kind)` for a kind with no entries yet adds an empty `Entries` in memory; `toJson`
  drops empty kinds before writing. The particle kind is matched by id (`Entries.PARTICLE_KIND = "particle"`): its
  lists are the 1.3.0 fields. A hand-written `"particle"` under `entries`/`everywhere` is merged into them on load.
- `KindRules` is a static registry: a test's kind stays registered for later tests (harmless; it gets rebuilt too).
  Two `FilterKind`s with one id but different flags throw.
- Static listener lists. Tests that add a listener must remove it afterwards: `onChange` and `onRulesChanged`
  return a remover. Tests that set a world must reset it with `WorldKey.set(null, null, null)`.
- Unit tests get no `FilterRules` rebuild unless they register `CoreConfig.onRulesChanged(FilterRules::rebuild)`
  themselves.
- Render Filter (branch `render`) exists only for 1.21.1-neoforge; its run folders are `run/render-1.21.1-neoforge`
  and `run/render-1.21.1-neoforge-bench` because Particle Filter's 1.21.1 build already uses `run/1.21.1-neoforge`.
- Render Filter's bench and `/renderfilter` commands set test rules (in memory) that replace the saved ones; any
  setter switches to them, `RenderFilter.useSavedRules()` / `/renderfilter saved` goes back. At start it uses the
  saved rules. `AutoTest` snapshots and restores which rules were in use.
- `RenderRules.inZone` answers for test zones even while the test rules are off or list no types (the bench counts
  wheels by it), but saved zones count only when they hide something of a render kind (`ResolvedRules` drops the rest).
- Gradle paths name the branch since step 3.4: `:particle:1.21.1-neoforge:runClientTest`, `:core:1.20.1-forge:test`.
  Only Particle Filter's builds have runs. The root `versions/` folder is a leftover of the one-jar build (ignored
  build output, safe to delete); each branch has its own `versions/` now.
- `build/libs/1.3.0/` now holds the split build's Particle Filter jars, which need the core; the 1.3.0 release jars
  are on GitHub and CurseForge. Particle Filter's `mod.version` stays 1.3.0 until its next release bump.
- On Forge both mods' constructors run at once, so anything a module registers must be thread-safe and must not
  depend on the core's setup having run (the registries and listener lists are; `KindRules.of` shares
  `rebuildAll`'s lock). On NeoForge Particle Filter runs after the core (ordering AFTER).
- On Forge 1.20.1 every mod's client setup runs at once. The core must read its module registry lazily, or at load
  complete. `ModuleRegistries` is read only when the game asks (keys, commands, ticks) or a menu opens.
- Registration order is the order everything shows and runs in: sidebar pages, settings, guide sections, keys in
  Controls, and tick work. Today `TICK` interleaves core work (`GameWorld.update`, the flush, pending screens) with
  particle work (its keys). The core's own tick work and pages have fixed places (`FIRST`, `CORE`); the scan's tick is
  the core's since 4.3a.
- A render scan pushes every renderer call on `RenderProfiler`'s stack while it runs (not only those within the
  radius), so nested renderers balance; `onFrame` clears the stack each frame. Both render scanners share one
  recording (`RenderScan`): the first `finish` sums up and the second takes its kind's part of the same results.
- The Scan page lists a render type by everything loaded within the radius, not only what was drawn during the scan;
  only drawn ones are timed. On the renderer path an object out of view makes no call, so this matters there.

## How to verify
- `mise exec -- ./gradlew test`: unit tests of both mods on both versions. Count them from
  `<core|particle>/versions/<v>/build/test-results/test/*.xml` (258 core + 38 Particle Filter as of 2026-12-21; the scan's
  tests moved to the core in 4.3a).
- `mise exec -- ./gradlew :particle:1.21.1-neoforge:runClientTest`, then `:particle:1.20.1-forge:runClientTest`. The
  log should say "38 of 38 passed" (as of 2026-12-21).
- Pixel compare for a GUI step (as in 1.3): a temporary `pftest/PixelTests` (in `particle/src/gametest/` since 3.4) registered in `Runner`, run with
  `-Ponly=pixel` on the commit before and after. It sets the window to `new CoreConfig.Window(140, 110, 500, 250)` so
  the world shows above and left of it, makes zones at `(-2,93,3) 3×2×3`, `(3,92,3) 3×2×3`, `(6,92,3) 2×3×2`,
  `(7,90,-4) 3×3×3`, scans smoke at `(-5,94,4)` and flame at `(-1,94,4)` (flame hidden in the first zone), waits 100
  ticks for the particles to die, then screenshots each scene twice, 30 ticks after moving the mouse. Compare with
  PIL `ImageChops.difference(...).getbbox()`. Delete the test and the `Runner` line before committing.
- The pixel test is saved at `/home/mini/Work/notes/particle-filter/PixelTests.java` (scenes: each page with its
  badges, the zone editor with entries and empty, the last page reopened, a hovered and a clicked sidebar button, a
  running scan, the guide, the settings); its header says how to drop it in. Its imports and keys are as of step 4.3a
  (`filtercore.scan.Scan`); for an older "before" run, put the old names back (`particlefilter.scan.ParticleScan`
  before `321321e`, every `particlefilter.*` name before `605548b`).
- Pixel compare caveats (step 1.6): run "before" in this checkout, not a git worktree (stash the work with
  `git stash push -u -- src CLAUDE.md`, back up `src/` first, pop it after): a worktree's fresh run folder gave
  different world shading. Turn clouds off in the test (`MC.options.cloudStatus().set(CloudStatus.OFF)`). Even then the
  world behind the menu shaded ±1 level differently between the old and new code (the window is 95% opaque, `0xF2`),
  while repeat runs of the same code matched exactly; the cause wasn't found. So when the whole image differs, check
  that no pixel differs by more than 1 and that no opaque card pixel (`0xFF1A1D23`) changed: a real change to the
  menu changes text and cards by far more than 1.

## Running in the background
Nothing. `render/shaderpacks/` (untracked) has Complementary Reimagined r5.9.3 again, copied from the private repo for
the shader bench.
