#!/usr/bin/env bash
# Writes the GitHub release notes of one mod's release to stdout: its changelog section, the AI disclosure, which mods
# it needs, which jar to install for each Minecraft version and loader, and each jar's SHA-256.
#
#   scripts/release-notes.sh <filtercore|particlefilter|renderfilter> <version>
#
# Needs the jars in build/libs/<version>/ (./gradlew buildAndCollect). The release workflow runs it; run it locally to
# preview the notes.
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/mods.sh

(($# == 2)) || { sed -n '2,8p' "$0" >&2; exit 1; }
mod=$1 version=$2
mod_info "$mod"
repo=https://github.com/Minihercules317/particle-filter

changelog=$(changelog_section "$MOD_CHANGELOG" "$version")
[[ -n $changelog ]] || { echo "$MOD_CHANGELOG has no '## $version' section" >&2; exit 1; }

printf '%s\n\n' "$changelog"
echo "> **AI disclosure:** the code for this mod was written by Claude, an AI model by Anthropic. Minihercules317 contributed $MOD_CREDIT, not the code. See the README's [Who did what]($repo#who-did-what) section."
echo
for required in $MOD_REQUIRES; do
  (
    mod_info "$required"
    # The oldest version the jar accepts: the metadata asks for the version the core had when this mod was built.
    needed=$(branch_version "$MOD_BRANCH")
    where="[GitHub]($repo/releases/tag/$required-v$needed)"
    [[ -n $MOD_CF_SLUG ]] && where="[CurseForge](https://www.curseforge.com/minecraft/mc-mods/$MOD_CF_SLUG) (the CurseForge app installs it for you) or $where"
    echo "**Requires $MOD_NAME $needed or newer:** $where."
    echo
  )
done
echo "**Install:** put the jar for your Minecraft version and loader in your \`mods\` folder (client only), replacing any older version:"
echo
for target in $MOD_TARGETS; do
  jar=$(jar_path "$mod" "$version" "$target")
  [[ -f $jar ]] || { echo "Missing $jar; build it first (./gradlew buildAndCollect)" >&2; exit 1; }
  case ${target#*-} in
    neoforge) loader=NeoForge ;;
    forge) loader=Forge ;;
    *) loader=${target#*-} ;;
  esac
  echo "- Minecraft ${target%%-*}, $loader: \`$(basename "$jar")\`"
done
echo
echo "SHA-256:"
echo
for target in $MOD_TARGETS; do
  jar=$(jar_path "$mod" "$version" "$target")
  echo "- \`$(basename "$jar")\`: \`$(sha256sum "$jar" | cut -d' ' -f1)\`"
done
