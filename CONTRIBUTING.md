# Contributing

This guide is for people who know Java but are new to this project. It covers setting up, building, testing, where
things are, the conventions that matter, and the words the code uses. `CLAUDE.md` is the much more detailed reference
written for the AI that writes the code; you don't need to read it, but it's there when you want every detail.

## Who writes the code

All code in this repository so far was written by Claude, Anthropic's AI model, working in Claude Code. The project
owner, Minihercules317, contributes the ideas, design decisions, testing, screenshots and icon, and does not write
code. This is stated plainly in the README ("Who did what"), the mod metadata, the changelogs and the store pages, and
it has to stay accurate. So:

- Credits name whoever actually wrote something. If you contribute, you're credited by name for what you did, in the
  README's "Who did what" and in the changelog of the release that includes it.
- In your pull request, say whether you wrote the code yourself or with an AI tool, and which one. Either is welcome;
  we just need the credits to be true.
- Never edit the credits to overstate anyone's part, including the owner's.

## What's in the repository

Three Minecraft mods, all client-side only, built from one repository:

| Mod | Folder | What it does | Versions |
|---|---|---|---|
| **Filter Core** (`filtercore`) | `core/` | The shared part: the menu, zones, saved rules, the scan, commands and keybinds. Filters nothing on its own. | NeoForge 1.21.1, Forge 1.20.1 |
| **Particle Filter** (`particlefilter`) | `particle/` | Hides chosen particles, everywhere or inside zones. Needs Filter Core. | NeoForge 1.21.1, Forge 1.20.1 |
| **Render Filter** (`renderfilter`) | `render/` | Hides or freezes the drawing of chosen block entities and entities. Needs Filter Core; works with Flywheel (which Create brings) but doesn't need it. In development, not released. | NeoForge 1.21.1 only |

Each mod ships as its own jar, and each is released on its own.

Other folders: `design/` holds design notes and the current state of work (`design/HANDOFF.md`); `docs/` is the
project website (GitHub Pages) and README images; `scripts/` holds release helpers; `.github/workflows/` builds every
push and publishes releases.

## Setup

You need a JDK 21 and git. Gradle comes with the repository (`./gradlew`), and it downloads the JDK 17 the Forge
1.20.1 build needs by itself.

The project's own setup uses [mise](https://mise.jdx.dev/) to pick the JDK. If you use mise too, create a file named
`mise.toml` in the repository root (it isn't committed, since it's per machine) containing:

```toml
[tools]
java = "temurin-21"
```

and put `mise exec --` in front of every Gradle command, as below. With a JDK 21 on your `PATH` already, leave out
`mise exec --`.

The first build downloads Minecraft, the mod loaders and their dependencies, so it takes a while.

## Building

```sh
mise exec -- ./gradlew build buildAndCollect
```

This compiles every mod for every Minecraft version, runs the unit tests and copies the jars to
`build/libs/<version>/`, for example `build/libs/1.4.0/particlefilter-neoforge-1.4.0+1.21.1.jar`.

To build just one mod for one version, name its Gradle project, `:<mod folder>:<minecraft version>-<loader>`:

```sh
mise exec -- ./gradlew :particle:1.20.1-forge:build
mise exec -- ./gradlew :core:1.21.1-neoforge:build
mise exec -- ./gradlew :render:1.21.1-neoforge:build
```

Each mod's version number is in `stonecutter.properties.toml`, under `[core]`, `[particle]` or `[render]`. Leave
version numbers alone; they change only when a release is made.

### Running the game

```sh
mise exec -- ./gradlew :particle:1.21.1-neoforge:runClient
mise exec -- ./gradlew :particle:1.20.1-forge:runClient
mise exec -- ./gradlew :render:1.21.1-neoforge:runClient
```

These start a development copy of Minecraft with Filter Core and that filter loaded (Render Filter's also loads
Create, so there's something to filter; add `-PnoFlywheel=true` to try it without Flywheel and Create). Each keeps its
own game folder under `run/`, which git ignores. Render Filter's dev runs also have `/renderfilter`, its dev commands
(test rules, A/B tests, profiling), which players' games don't get.

## Two Minecraft versions from one source (Stonecutter)

The mods are built for NeoForge 1.21.1 and Forge 1.20.1 from the same source files, using
[Stonecutter](https://stonecutter.kikugie.dev/). Where the two versions need different code, the source holds both,
marked with special comments:

```java
//? if >1.20.1 {
code for 1.21.1
//?} else {
/*code for 1.20.1
*///?}
```

Stonecutter keeps the code of the "active" version as normal code and comments out the other. The active version is
1.21.1-neoforge. To work on the 1.20.1 code (so that your IDE sees it as code), switch:

```sh
./gradlew "Set active project to 1.20.1-forge"
```

This rewrites the comments in the source files. **Switch back before you commit:**

```sh
./gradlew "Reset active project"
```

Afterwards `stonecutter.gradle.kts` should say `stonecutter active "1.21.1-neoforge"`. (Render Filter exists only for
1.21.1, so it is left out while 1.20.1 is active.)

Keep differences between the versions small. Code that talks to the mod loader lives in each mod's `loader/` package
(`NeoForgeEntry` and `ForgeEntry`).

## Tests

There are three kinds. Run the ones that cover what you changed, and say in your pull request which you ran.

### Unit tests

```sh
mise exec -- ./gradlew test                       # every mod, every version
mise exec -- ./gradlew :core:1.20.1-forge:test    # one mod, one version
```

They're JUnit 5 tests in `core/src/test/java/filtercore/` and `particle/src/test/java/particlefilter/`, one test class
per class tested, in the same package. `build` runs them too, and so does CI on every push and pull request. The report
is in `<core|particle>/versions/<version>/build/reports/tests/test/index.html`.

They run without starting the game. Minecraft's plain value classes (such as `BlockPos`, `AABB` and
`ResourceLocation`) work in them; anything that needs the game running (registries, rendering,
`Minecraft.getInstance()`) doesn't. So logic is written to take plain inputs where it can, which keeps it testable.

### In-game tests

```sh
mise exec -- ./gradlew :particle:1.21.1-neoforge:runClientTest
mise exec -- ./gradlew :particle:1.20.1-forge:runClientTest
mise exec -- ./gradlew :particle:1.21.1-neoforge:runClientTest -Ponly="zone"   # only tests whose name contains "zone"
```

These start a real game with Filter Core and Particle Filter in a fresh empty world, and play through the mods: they
spawn particles, scan, hide things, click and type in the menu, and check the results. A run takes about a minute and
opens no visible window, but it does need a graphical desktop, so CI doesn't run them. Results go to
`run/<version>-test/results.txt`, with a screenshot of each failed test and of every screen at the smallest and
largest window size. Run them on both versions before a pull request that touches the game.

The tests live in `particle/src/gametest/java/pftest/` (`BasicTests`, `HereTests`, `MenuTests`). This is a third,
test-only mod that is never put in a jar. They run on their own thread: touch the game only inside `Game.get(...)` or
`Game.run(...)`, and wait with `Game.ticks(...)` or `Game.waitFor(...)`.

### Render Filter's bench

Render Filter's few unit tests are in `render/src/test/java/renderfilter/` and run with the others. Most of it needs a
running game, so its main test is a "bench": a world built from vanilla, Create and Mekanism blocks that it hides,
freezes and measures.

```sh
mise exec -- ./gradlew :render:1.21.1-neoforge:runBench -Ponly=check
```

`check` takes a few minutes and should end with "All checks passed" in
`run/render-1.21.1-neoforge-bench/results.txt`. Other modes (`mixed`, `perf`, `fly`, and more) are listed in
`CLAUDE.md`; the ones that measure frame times only mean something while no other game is running.

### What isn't covered

Walking around while the menu is open, how things look and feel, and other mods' particles are checked by hand. The
owner plays each release in a large modpack before it goes out.

## A map of the code

Each mod's Java source is in `<folder>/src/main/java/<mod id>/`, its texts in
`<folder>/src/main/resources/assets/<mod id>/lang/en_us.json`.

### The boundary: `filtercore.api`

A filter mod uses Filter Core **only** through the package `filtercore.api`. Everything else in the core may change
between versions; the API is frozen, so a released filter mod keeps working with a newer core. The build enforces
this: `checkCoreApi` (part of `build`) fails if Particle Filter's or Render Filter's code imports any other core
package. If a filter needs something new from the core, add it to the API (often to the `Core` class) rather than
reaching around it, and treat any change to the API as a big deal. Tests and the test-only mods may reach further.

`core/src/main/java/filtercore/api/package-info.java` is the summary of the API. The main pieces:

- `FilterKind`: one kind of thing that can be hidden, such as particles.
- `EntryPattern`: the rule entries all kinds share (see the glossary).
- `ModuleRegistries`: the ordered lists a filter adds itself to: keybinds, tick work, commands, kinds, scanners,
  settings switches and help sections.
- `Scanner`, `KindMenu`, `Rules`, `ResolvedRules`, `Core`: how a filter's kind shows in the scan and the menu, how its
  rules are checked quickly, and everything else a filter may ask the core.

### Filter Core (`core/src/main/java/filtercore/`)

- `FilterCore`: the core's setup. Loads the config, registers `/filter`, its own keybinds, its pages and settings.
- `loader/`: entry points for NeoForge and Forge.
- `config/`: the saved rules, zones and settings in `config/filtercore.json`. `CoreConfig` holds them and is what the
  rest of the code calls; `ConfigFile` reads and writes the file safely; `ConfigData` is the file's layout;
  `ConfigSection` lets a module keep its own settings in the file; `Zone` is one zone.
- `filter/`: `KindRules` compiles each kind's saved rules into a fast, read-only form.
- `scan/`: the scan. `Scan` runs it and keeps the results; `ResultTree` sorts them into folders; `FittedZones` and
  `ZoneFit` work out the zones that Here makes.
- `gui/`: the menu. `FilterMenuScreen` is the menu window (sidebar, header, current page), `BaseScreen` the base
  class every core screen shares, `gui/page/` the Scan, Hidden and Zones pages (the Scan page's controls and texts are
  in `ScanControls` and `ScanTexts`), `ZoneEditScreen` the zone editor, `GuideScreen` the help and `SettingsScreen` the
  settings opened from the mod list (both small windows built on `DialogScreen`), `ConfirmDelete` the Delete buttons
  that ask for a second press, `Theme` the colours, `widget/` the buttons, switches and lists.
- `render/`: zone outlines drawn in the world.
- `world/`: which world and dimension the player is in.
- `mixin/`: one small hook, for walking while the menu is open.

### Particle Filter (`particle/src/main/java/particlefilter/`)

- `ParticleFilter`: adds the particle kind, its scanner, keybinds and help sections to the core's registries.
- `mixin/ParticleEngineMixin`: the hook in the game's particle engine where every particle is checked as it spawns,
  and hidden ones are never created.
- `mixin/FireworkStarterMixin`: lets fireworks explode while their particles are hidden, as the game's code for them
  expects every particle it asks for.
- `filter/`: the particle rules (`FilterRules`), particle names (`ParticleKey`) and particle entries
  (`ParticlePattern`).
- `scan/ParticleScanner`: the particle rows of the Scan page.

### Render Filter (`render/src/main/java/renderfilter/`)

- `RenderFilter`: setup. `RenderKinds`: its three kinds (block entities, frozen block entities, entities).
- `mixin/` and `FlywheelHook`: where drawing is skipped for hidden types. `Flywheel` is the only way in to
  `FlywheelHook`, and only when Flywheel is installed, so the mod runs without it.
- `RenderFreeze`: freezing (see the glossary). `RenderScan`, `RenderScanner`, `RenderProfiler`: measuring what each
  type costs to draw, for the Scan page.

## Conventions that matter

### Changes and tests

- **A bug fix starts with a test that fails without the fix.** Write the test, see it fail, then fix. Use an in-game
  test if a unit test can't reach the bug.
- A change in behaviour updates the tests that describe that behaviour, in the same commit. Never weaken a test just
  to make it pass.
- **A compiler warning stops the build.** Every build compiles with all of Java's checks (`-Xlint:all`) and treats a
  warning as an error, so CI catches it. Fix the warning; if it can't be fixed, mark that one spot with
  `@SuppressWarnings` and a comment saying why. The Forge 1.20.1 build skips three checks the shared code can't meet
  there (see `build.forge.gradle.kts`).
- Don't break players' saved data. The config file's format, the language keys and the keybind names
  (`key.particlefilter.*`) stay as they are, so older versions can still read the file and players keep their binds.
  The config tests include "golden" files from older versions that must keep loading.

### The menu

- **Never rebuild a screen while the player is typing in a number box or dragging a slider.** The box would lose focus
  and a half-typed value would snap back. Rebuild only the list (`BaseScreen.replaceRows`), or wait until they're done
  (`BaseScreen.isTyping`, `BaseScreen.isDraggingSlider`).
- The window can be moved and resized, from 500 × 250 up to the whole screen. Pages lay out only from the window's
  content area, so a new layout must work at every size; check it at the smallest.
- Text wraps rather than being cut off with "…" (`BaseScreen.wrap`, `drawLines`). Only button labels, page titles and
  lines with a tooltip showing the full text may be shortened.
- Drawing runs every frame, so work that compares rules with scan results is remembered until its inputs change, not
  redone each frame.
- Pixel positions that depend on each other are named constants derived from each other, not repeated numbers.
  Colours live in `Theme`, never written out in a widget.
- Before writing something a second time, look for the shared piece: `ConfirmDelete` for a Delete button that asks
  for a second press, `DialogScreen` for a small window with a title and a list, `ZoneBounds` for "is this point in
  the zone".
- All player-facing text goes through the language files, each key prefixed with its mod's id (`filtercore.`,
  `particlefilter.`, `renderfilter.`). Word it for any source of unwanted particles or lag, not one machine or
  modpack.

### Commits

- Messages describe the change: "Fix zone resize", "Bump version to 1.2.0". Not "Release 1.2.0" or "Updates".
- One logical change per commit.
- Switch Stonecutter back to 1.21.1-neoforge before committing (see above).
- Images in the README, website or store pages must be honest: before and after shots differ only in particles, and
  nothing is painted out.

## Glossary

**Kind.** One sort of thing a filter hides: `particle` (Particle Filter), `block_entity`, `frozen_block_entity` and
`entity` (Render Filter). In code, a `FilterKind`. Rules and zones keep their entries separately per kind, and each
kind's rules are compiled on their own.

**Entry (or pattern).** One rule, written as text, saying what to hide. Every kind uses the same grammar
(`EntryPattern`):
- an exact id: `minecraft:flame`
- everything from one mod: `geore:*`
- for kinds that record where something came from, a source after `@`: `*@minecraft:stone` (every particle made from
  stone), `*@geore:*` (made from any GeOre block), `minecraft:block@#c:ores` (debris from any block in the `#c:ores`
  tag)
- for block entities, in zones only, a bare `*`: everything of that kind inside the zone.

An entry can be switched off without deleting it, so it is kept but not applied.

**Zone.** A box of blocks in one world and dimension, with a name. Entries listed in a zone apply only inside it.
In code, `Zone`.

**Everywhere.** The list of entries that apply in every world and place. Each entry is either hidden Everywhere or in
some zone (or both).

**Here.** The Scan page's second switch on each row: hide this only around where it was scanned. It adds the entry to
the zone at the scanned block, or makes new zones fitted to where the thing was seen (`FittedZones`): one zone per
"source", a cluster of spots close together.

**Active rules.** A switch in the menu (and a keybind) choosing which rules apply right now: all, only Everywhere,
only zones, or none. The rules themselves are kept either way. In code, `FilterMode`.

**Show All.** A keybind that pauses every rule only while it is held, to compare with and without.

**Scan.** Pressing Scan records, for a few seconds, everything happening within a radius of the block the player is
looking at, then lists it on the Scan page by how often or how expensively it appeared, with Everywhere and Here
switches. In code, `Scan`.

**Scanner.** One kind's part of a scan: what it records while the scan runs and how its rows read. Particle Filter's
is `ParticleScanner`; Render Filter adds one per kind. In code, the `Scanner` interface.

**Freeze.** Render Filter's gentler alternative to hiding a block entity: it is drawn once, the result is kept and
redrawn every frame, so it stays visible but no longer animates, and it costs far less to draw. A frozen copy is made
again when the block changes. In code, `RenderFreeze` and the `frozen_block_entity` kind.

**Snapshot.** The compiled, read-only form of a kind's rules. Particles spawn constantly, sometimes from several
threads, so the rules are never changed in place: when the player changes anything, a new snapshot is built and
swapped in whole, and every check reads whichever snapshot is current, without locking. In code, `KindRules`,
`ResolvedRules`, `FilterRules` and `RenderRules`.

**Legacy key.** A name kept from an older version so that old data still works. Two kinds show up in the code:
- `WorldKey.legacyKey`: before 1.3.0, a singleplayer world's zones were saved under the world's display name; now they
  are saved under its save folder. When a player joins a world, zones still saved under the old name are moved to the
  new one. A LAN world's zones move the same way, from its address to its name (`WorldKey.setServer`).
- The keybind names `key.particlefilter.*`: Filter Core's own keybinds still use Particle Filter's old names, so binds
  players saved in `options.txt` before the split keep working. They must not be renamed.

## Sending a change

1. Fork the repository and branch from `main`.
2. Make the change, with tests as described above.
3. Run `mise exec -- ./gradlew build` and, if the change touches the game, the in-game tests on both versions.
4. Open a pull request into `main`. Say what you changed and why, which tests you ran, and who or what wrote the code
   (see "Who writes the code" at the top).

CI builds every pull request and runs the unit tests. Releases are made by the owner; please don't change version
numbers or the changelogs' released sections. You may add a line for players under `## Unreleased` in the changelog
of the mod you changed (`CHANGELOG.md` for Particle Filter, `core/CHANGELOG.md` for Filter Core), written for players,
not developers.
