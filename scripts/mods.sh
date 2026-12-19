# What each mod's release needs. Sourced by scripts/release-notes.sh, scripts/publish-curseforge.sh and the release
# workflow (.github/workflows/release.yml); run from the repo root.
#
# Each mod is released on its own, from a tag "<mod id>-v<version>" (filtercore-v1.0.0, particlefilter-v1.4.0).
# Particle Filter's releases up to 1.3.0 were tagged "v<version>", before Filter Core existed.

MODS=(filtercore particlefilter renderfilter)

# Sets, for mod [id]: MOD_BRANCH (its table in stonecutter.properties.toml and its source folder), MOD_NAME,
# MOD_CHANGELOG, MOD_TARGETS (its builds, <mc>-<loader>), MOD_REQUIRES (mod ids it needs, released before it),
# MOD_CF_ID and MOD_CF_SLUG (its CurseForge project; empty until it has one) and MOD_CREDIT (what the owner did,
# for the AI disclosure). Fails for an unknown id.
mod_info() {
  case $1 in
    filtercore)
      MOD_BRANCH=core MOD_NAME="Filter Core" MOD_CHANGELOG=core/CHANGELOG.md
      MOD_TARGETS="1.21.1-neoforge 1.20.1-forge" MOD_REQUIRES=""
      # Filled in once the owner has made the project on CurseForge.
      MOD_CF_ID="" MOD_CF_SLUG=""
      MOD_CREDIT="the idea, design decisions and in-game testing" ;;
    particlefilter)
      MOD_BRANCH=particle MOD_NAME="Particle Filter" MOD_CHANGELOG=CHANGELOG.md
      MOD_TARGETS="1.21.1-neoforge 1.20.1-forge" MOD_REQUIRES="filtercore"
      MOD_CF_ID=1760372 MOD_CF_SLUG=particle-filter
      MOD_CREDIT="the idea, design decisions, in-game testing, the screenshots and recordings, and the hand-drawn icon" ;;
    renderfilter)
      # Not released yet (a later decision); it also needs Flywheel, which its relations will have to name.
      MOD_BRANCH=render MOD_NAME="Render Filter" MOD_CHANGELOG=render/CHANGELOG.md
      MOD_TARGETS="1.21.1-neoforge" MOD_REQUIRES="filtercore"
      MOD_CF_ID="" MOD_CF_SLUG=""
      MOD_CREDIT="the idea, design decisions and in-game testing" ;;
    *) echo "Unknown mod '$1' (one of: ${MODS[*]})" >&2; return 1 ;;
  esac
}

# The mod.version of [branch] in stonecutter.properties.toml.
branch_version() {
  sed -n "/^\[$1\]/,/^\[/ s/^mod\.version = \"\(.*\)\"/\1/p" stonecutter.properties.toml
}

# The "## [version]" section of changelog [file], without its heading.
changelog_section() {
  [[ -f $1 ]] || return 0
  awk -v v="$2" '$0 == "## " v {on = 1; next} /^## / {on = 0} on' "$1" | sed '/./,$!d'
}

# The jar of mod [id], [version], for build [target] (<mc>-<loader>), as ./gradlew buildAndCollect writes it.
jar_path() {
  local mc=${3%%-*} loader=${3#*-}
  echo "build/libs/$2/$1-$loader-$2+$mc.jar"
}
