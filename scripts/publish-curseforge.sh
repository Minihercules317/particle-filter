#!/usr/bin/env bash
# Uploads one mod's jars in build/libs/<version>/ (one per Minecraft version and loader) to its CurseForge project,
# each as its own file with its own game versions, marking the mods it needs (Filter Core) as required dependencies.
#
#   scripts/publish-curseforge.sh [--dry-run] [--type release|beta|alpha] <filtercore|particlefilter|renderfilter> [version]
#
# Projects, builds and dependencies are in scripts/mods.sh. The version defaults to the mod's mod.version in
# stonecutter.properties.toml. The changelog is that version's section of the mod's changelog. A mod's dependencies
# must already be on CurseForge (an unknown one fails the upload), so release Filter Core before the mods needing a
# newer one. The API token is read from ~/.config/curseforge/token (or $CURSEFORGE_TOKEN_FILE) and is never printed;
# it's passed to curl through a temporary header file so it doesn't appear in the process list.
# --dry-run checks the token, resolves the game versions and prints what would be uploaded, without uploading.
set -euo pipefail

API=https://minecraft.curseforge.com/api
# CurseForge game versions ("type-slug:name") for each build, keyed like the Stonecutter projects: <mc>-<loader>.
declare -A GAME_VERSIONS=(
  [1.21.1-neoforge]="minecraft-1-21:1.21.1 modloader:NeoForge environment:Client"
  [1.20.1-forge]="minecraft-1-20:1.20.1 modloader:Forge environment:Client"
)
TOKEN_FILE=${CURSEFORGE_TOKEN_FILE:-$HOME/.config/curseforge/token}

cd "$(dirname "$0")/.."
source scripts/mods.sh

dry_run=false
release_type=release
mod=""
version=""
while (($#)); do
  case $1 in
    --dry-run) dry_run=true ;;
    --type) release_type=$2; shift ;;
    -h | --help) sed -n '2,13p' "$0"; exit 0 ;;
    *) if [[ -z $mod ]]; then mod=$1; else version=$1; fi ;;
  esac
  shift
done
[[ $release_type =~ ^(release|beta|alpha)$ ]] || { echo "--type must be release, beta or alpha" >&2; exit 1; }
[[ -n $mod ]] || { echo "Name the mod: one of ${MODS[*]}" >&2; exit 1; }
mod_info "$mod"
[[ -n $version ]] || version=$(branch_version "$MOD_BRANCH")
project_id=$MOD_CF_ID
if [[ -z $project_id ]]; then
  $dry_run || { echo "$MOD_NAME has no CurseForge project yet: set MOD_CF_ID and MOD_CF_SLUG in scripts/mods.sh" >&2; exit 1; }
  echo "Note: $MOD_NAME has no CurseForge project yet (scripts/mods.sh); a real upload would stop here." >&2
fi

# CurseForge slugs of the mods it needs, marked as required dependencies on each file.
relations=()
for required in $MOD_REQUIRES; do
  slug=$(mod_info "$required" && echo "$MOD_CF_SLUG")
  if [[ -z $slug ]]; then
    $dry_run || { echo "$required, which $MOD_NAME needs, has no CurseForge project yet (scripts/mods.sh)" >&2; exit 1; }
    echo "Note: $required, which $MOD_NAME needs, has no CurseForge project yet; a real upload would stop here." >&2
    slug="<$required: no project yet>"
  fi
  relations+=("$slug")
done

# <mod>-<loader>-<version>+<mc>.jar, as written by ./gradlew buildAndCollect; every build of the mod needs its jar.
declare -A jars=()
for target in $MOD_TARGETS; do
  [[ -n ${GAME_VERSIONS[$target]:-} ]] || { echo "No CurseForge game versions for $target in this script" >&2; exit 1; }
  jar=$(jar_path "$mod" "$version" "$target")
  [[ -f $jar ]] || { echo "Missing $jar; build it first (mise exec -- ./gradlew buildAndCollect)" >&2; exit 1; }
  jars[$target]=$jar
done
[[ -s $TOKEN_FILE ]] || { echo "No token in $TOKEN_FILE" >&2; exit 1; }

changelog=$(changelog_section "$MOD_CHANGELOG" "$version")
[[ -n $changelog ]] || { echo "$MOD_CHANGELOG has no '## $version' section" >&2; exit 1; }
changelog+=$'\n\n'"*This mod's code was written by Claude, an AI model by Anthropic; Minihercules317 contributed $MOD_CREDIT. Details are linked on the project page.*"

header=$(mktemp)
trap 'rm -f "$header"' EXIT
chmod 600 "$header"
printf 'X-Api-Token: %s\n' "$(<"$TOKEN_FILE")" >"$header"

# Saves the response of GET $API/$1 to file $2; the version list is too big to pass around as an argument.
api_get() {
  local status
  status=$(curl -sS -o "$2" -w '%{http_code}' -H @"$header" "$API/$1")
  if [[ $status != 200 ]]; then
    echo "GET $1 failed (HTTP $status); is the token valid?" >&2
    exit 1
  fi
}

types_file=$(mktemp)
versions_file=$(mktemp)
trap 'rm -f "$header" "$types_file" "$versions_file"' EXIT
api_get game/version-types "$types_file"
api_get game/versions "$versions_file"

# Resolves "type-slug:name" pairs to CurseForge's numeric game version ids, as a JSON list.
resolve_versions() {
  python3 -I -c '
import json, sys
types = {t["slug"]: t["id"] for t in json.load(open(sys.argv[1]))}
versions = json.load(open(sys.argv[2]))
ids = []
for wanted in sys.argv[3:]:
    slug, name = wanted.split(":", 1)
    match = [v["id"] for v in versions if v["name"] == name and v["gameVersionTypeID"] == types.get(slug)]
    if len(match) != 1:
        sys.exit(f"Game version {wanted!r}: expected 1 match, found {len(match)}")
    ids.append(match[0])
print(json.dumps(ids))
' "$types_file" "$versions_file" "$@"
}

# Resolve every build's versions before uploading anything, so a bad entry can't leave a release half uploaded.
declare -A version_ids=()
for target in "${!jars[@]}"; do
  # shellcheck disable=SC2086 # one word per game version
  version_ids[$target]=$(resolve_versions ${GAME_VERSIONS[$target]})
done

echo "Mod:      $MOD_NAME $version"
echo "Project:  ${project_id:-<none yet>}${MOD_CF_SLUG:+ ($MOD_CF_SLUG)}"
echo "Requires: ${relations[*]:-nothing}"
echo "Type:     $release_type"
for target in "${!jars[@]}"; do
  jar=${jars[$target]}
  echo "File:     $jar ($(stat -c %s "$jar") bytes, sha256 $(sha256sum "$jar" | cut -c1-16)…)"
  echo "          ${GAME_VERSIONS[$target]} -> ${version_ids[$target]}"
done
echo "Changelog:"
sed 's/^/  | /' <<<"$changelog"

# Each file's metadata, made before anything is uploaded (and shown by --dry-run).
declare -A metadata=()
for target in "${!jars[@]}"; do
  jar=${jars[$target]}
  metadata[$target]=$(python3 -I -c '
import json, sys
meta = {"changelog": sys.argv[1], "changelogType": "markdown", "displayName": sys.argv[2],
        "gameVersions": json.loads(sys.argv[3]), "releaseType": sys.argv[4]}
required = sys.argv[5:]
if required:
    meta["relations"] = {"projects": [{"slug": slug, "type": "requiredDependency"} for slug in required]}
print(json.dumps(meta))
' "$changelog" "$(basename "$jar")" "${version_ids[$target]}" "$release_type" "${relations[@]}")
done

if $dry_run; then
  for target in "${!jars[@]}"; do
    echo "Metadata for $target (changelog left out):"
    python3 -I -c 'import json, sys; m = json.loads(sys.argv[1]); m.pop("changelog"); print("  " + json.dumps(m))' "${metadata[$target]}"
  done
  echo "Dry run: nothing uploaded."
  exit 0
fi

for target in "${!jars[@]}"; do
  jar=${jars[$target]}
  # Read the metadata from a file: a literal value containing ";" could be misread as curl field options.
  meta_file=$(mktemp)
  response=$(mktemp)
  printf '%s' "${metadata[$target]}" >"$meta_file"
  status=$(curl -sS -o "$response" -w '%{http_code}' -H @"$header" \
    -F "metadata=<$meta_file" -F "file=@$jar" "$API/projects/$project_id/upload-file")
  rm -f "$meta_file"
  if [[ $status != 200 ]]; then
    echo "Upload of $jar failed (HTTP $status):" >&2
    cat "$response" >&2
    rm -f "$response"
    exit 1
  fi
  file_id=$(python3 -I -c 'import json, sys; print(json.load(open(sys.argv[1]))["id"])' "$response")
  rm -f "$response"
  echo "Uploaded $(basename "$jar"): https://www.curseforge.com/minecraft/mc-mods/$MOD_CF_SLUG/files/$file_id"
done
echo "CurseForge may review the files before they become public."
