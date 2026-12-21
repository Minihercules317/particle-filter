---
name: release
description: Release a new version of one of this repo's mods (Particle Filter, Filter Core, later Render Filter) end to end — changelog, version bump, build and test, commit, tag (CI publishes the GitHub release), verify the jars and SHA-256s, upload to CurseForge, and review the CurseForge page. Use when the user says "release 1.4.0", "release Filter Core 1.0.1", "ship it", "publish a new version" or similar. Takes the mod and the version as arguments.
---

# Release workflow

Arguments: the mod (`particlefilter`, `filtercore` or `renderfilter`; default `particlefilter`) and its new version, e.g. `particlefilter 1.4.0` (no leading `v`). If the version is missing, suggest one from the changes since that mod's last tag (patch for fixes, minor for features) and ask.

Each mod is released on its own, from the tag `<mod>-v<version>` (`filtercore-v1.0.0`, `particlefilter-v1.4.0`); Particle Filter's tags up to 1.3.0 were `v<version>`. What each mod needs (changelog file, builds, CurseForge project, the mods it requires) is in `scripts/mods.sh`. Render Filter has no CurseForge project and isn't released yet: that is the owner's call.

## 0. Which mods this release takes
- A filter mod's metadata requires Filter Core at the version in `[core]` of `stonecutter.properties.toml` or newer. If that version isn't released yet (`git tag -l 'filtercore-v*'`, `gh release list`), or the core's code changed since its last tag (`git log filtercore-v<last>..HEAD -- core/`), release Filter Core first, with this same workflow, and the filter mod after it: CurseForge refuses a file whose required project or version it doesn't know.
- Releasing the core alone is fine when only the core changed and the filters' current jars still work with it (the API in `filtercore.api` kept compatible).

## 1. Check the state
- `git status` is clean and on `main`, up to date with `origin/main`.
- If the work is on a feature branch, merge it into `main` only once the docs and screenshots are ready: pushing `main` puts the website (`docs/`) live, and the CurseForge description loads `docs/images/` from `main`, so new screenshots keep the old file names. Pushing needs the owner's OK (the repo is public).
- `git log --oneline <last tag of this mod>..HEAD -- <its folder>` (`core/`, `particle/`, `render/`) lists what the release contains. If it's empty, stop and say so.
- The last run of the Build workflow on main is green (`gh run list --workflow build.yml -L 1`).

## 2. Changelog
- Add a `## <version>` section at the top of the mod's changelog (`CHANGELOG.md` for Particle Filter, `core/CHANGELOG.md` for Filter Core, `render/CHANGELOG.md` for Render Filter), below the intro, written for players: what changed and why it matters, not internal refactors. Follow the style of the earlier sections. If the changelog has an `## Unreleased` section (changes written down as they were made), rename it to `## <version>` and check it against the git log; the scripts read only the `## <version>` section.
- Keep the wording broad: any source of unwanted particles (or rendering), not just machines.
- Show the section to the user and wait for an OK. CI and CurseForge both publish it word for word.

## 3. Version bump, build, test
- Set `mod.version = "<version>"` under the mod's table (`[particle]`, `[core]` or `[render]`) in `stonecutter.properties.toml`. A filter mod requires the core version in `[core]` or newer, so a core bump also raises what the filters' next jars ask for.
- Check `stonecutter.gradle.kts` says `stonecutter active "1.21.1-neoforge"` (run `./gradlew "Reset active project"` if not).
- `mise exec -- ./gradlew build buildAndCollect` must pass (unit tests and the `checkCoreApi` check for every mod and version); it writes one jar per version and loader to `build/libs/<version>/`, each mod under its own version.
- Preview the release notes: `scripts/release-notes.sh <mod> <version>`.
- Play the in-game tests on both versions: `mise exec -- ./gradlew :particle:1.21.1-neoforge:runClientTest`, then `:particle:1.20.1-forge:runClientTest`. Every test must pass; look through the screenshots in `run/<mc>-<loader>-test/screenshots/`. For a core or Render Filter release, also `:render:1.21.1-neoforge:runBench -Ponly=check` ("All checks passed").
- Then ask the user to play with the new jars in their ATM10 instance (`mc-deploy pf`, with the game closed; it installs every mod's jar) and say whether anything feels off, mainly with other mods' particles. Don't tag until they have.

## 4. Commit, tag, push
- Commit the changelog and `stonecutter.properties.toml` as "Bump <mod name> to <version>" (repo-local noreply identity, plus the Co-Authored-By line).
- `git tag <mod>-v<version> && git push origin main <mod>-v<version>`. Pushing a tag is public and can't be quietly undone, so confirm with the user first. When releasing the core and a filter together, push the core's tag first and wait for its release (and its CurseForge upload) before the filter's.
- CI (`.github/workflows/release.yml`) checks that the tag matches the mod's `mod.version`, builds every jar and creates the GitHub release "<mod name> <version>" with that mod's jars. Its notes (`scripts/release-notes.sh`) are the changelog section, the AI disclosure, the mods it requires with links, which jar to install for each Minecraft version and loader, and each jar's SHA-256. Only Particle Filter's releases are marked "latest". Watch it with `gh run watch`.

## 5. Verify the release
- `gh release view <mod>-v<version>` shows one jar per build (`<mod>-<loader>-<version>+<mc>.jar`), and the notes include the AI disclosure and, for a filter mod, the Filter Core requirement.
- Download the assets to the scratchpad and compare each `sha256sum` with the SHA-256s in the notes.
- If the user wants extra notes (highlights, upgrade tips like the 1.1.0 release had), edit them with `gh release edit <tag> --notes-file ...`, and keep the disclosure and SHA-256.

## 6. CurseForge
- If the `CURSEFORGE_TOKEN` repo secret is set (`gh secret list`), the release workflow's `curseforge` job already uploaded the jars. Check that job's log for an "Uploaded" line per jar, and **don't upload again**.
- Otherwise: `scripts/publish-curseforge.sh --dry-run <mod> <version>`, show the output to the user, then run it without `--dry-run`. The script adds the AI disclosure to the changelog itself and marks the mods it requires (Filter Core) as required dependencies, so the CurseForge app installs them. It uploads every jar of the mod in `build/libs/<version>/` as a separate CurseForge file with its own game versions, and needs the CI jars or a local build of the same commit.
- CurseForge may review the file before it goes public. A filter's upload names Filter Core's project, so the core's project must exist (and its file should be approved) first.

## 7. Review the page
- WebFetch the mod's page (`https://www.curseforge.com/minecraft/mc-mods/<slug>`, slug in `scripts/mods.sh`) and its Files tab: the new files listed (or under review), Filter Core shown as a required dependency for a filter, the description current, and any new comments.
- The live description may have been edited on CurseForge: compare it with the notes copy first (`~/Work/notes/curseforge-description.md` for Particle Filter, `~/Work/notes/filtercore-curseforge.md` for Filter Core) and start from the live text.
- If the description should mention new features, update the notes copy (GitHub links stay at the bottom) and show the user the change before anyone pastes it.
- Report: release URL, SHA-256, CurseForge status, anything the user should do by hand.
