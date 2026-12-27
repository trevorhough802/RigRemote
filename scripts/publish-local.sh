#!/usr/bin/env bash
# Builds, tests and publishes the "latest" release from this machine, for when GitHub Actions
# can't run (for example the private repository's monthly build minutes are used up).
# Run from a clean checkout of main. Needs JDK 21, the Android SDK, jq, curl, and GitHub API access
# (GH_TOKEN with permission to write releases, or a proxy that adds it). Phones pick the build up at their next update check.
set -euo pipefail
cd "$(dirname "$0")/.."
REPO=${GITHUB_REPOSITORY:-trevorhough802/RigRemote}
API=https://api.github.com/repos/$REPO
auth=(); [ -n "${GH_TOKEN:-}" ] && auth=(-H "Authorization: Bearer $GH_TOKEN")
gh_api() { curl -fsS "${auth[@]}" -H "Accept: application/vnd.github+json" "$@"; }
gh_asset() { curl -fsSL "${auth[@]}" -H "Accept: application/octet-stream" "$API/releases/assets/$1"; }

[ -z "$(git status --porcelain --untracked-files=no)" ] || { echo "Commit or stash your changes first." >&2; exit 1; }
sha=$(git rev-parse HEAD)
git fetch -q origin main
[ "$sha" = "$(git rev-parse origin/main)" ] || { echo "HEAD is not origin/main; publish only what's on main." >&2; exit 1; }

# One past the published build, so the number always goes up (CI does the same).
rel=$(gh_api "$API/releases/tags/latest" || echo '{}')
vj_id=$(jq -r '.assets[]? | select(.name=="version.json") | .id' <<<"$rel")
published=0
if [ -n "$vj_id" ]; then
  published=$(gh_asset "$vj_id" | jq -r '.versionCode')
  [[ "$published" =~ ^[0-9]+$ ]] || { echo "Couldn't read the published build number." >&2; exit 1; }
fi
export BUILD_NUMBER=$((published + 1))
echo "Building 0.1.$BUILD_NUMBER from ${sha::7} (published: $published)"

./gradlew -q assembleRelease testDebugUnitTest
out=$(mktemp -d)
cp app/build/outputs/apk/release/app-release.apk "$out/RigRemote-latest.apk"
notes=$(git log -1 --format=%B | awk 'NR==1 && /^Merge pull request/ {next} NF {print; exit}' | cut -c1-200)
jq -n --argjson code "$BUILD_NUMBER" --arg name "0.1.$BUILD_NUMBER" \
  --arg sha "$(sha256sum "$out/RigRemote-latest.apk" | cut -d' ' -f1)" --arg commit "$sha" --arg notes "$notes" \
  '{versionCode: $code, versionName: $name, sha256: $sha, commit: $commit, notes: $notes}' > "$out/version.json"
cat "$out/version.json"

# Replace the "latest" pre-release.
old=$(jq -r '.id // empty' <<<"$rel")
[ -n "$old" ] && gh_api -X DELETE "$API/releases/$old" >/dev/null
gh_api -X DELETE "$API/git/refs/tags/latest" >/dev/null 2>&1 || true
body=$(jq -n --arg sha "$sha" --arg n "$BUILD_NUMBER" --arg when "$(date -u '+%Y-%m-%d %H:%M UTC')" '{
  tag_name: "latest", target_commitish: $sha, name: "Latest build (0.1.\($n))", prerelease: true,
  body: "Optimized build of \($sha[0:7]) on main, built \($when) outside GitHub Actions.\n\nInstall on your phone: download RigRemote-latest.apk and open it. New builds install over the old one and keep your presets and history."}')
new=$(gh_api -X POST -H "Content-Type: application/json" "$API/releases" -d "$body" | jq -r .id)
for f in RigRemote-latest.apk version.json; do
  ct=application/json; [ "$f" = RigRemote-latest.apk ] && ct=application/vnd.android.package-archive
  curl -fsS "${auth[@]}" -H "Content-Type: $ct" --data-binary @"$out/$f" \
    "https://uploads.github.com/repos/$REPO/releases/$new/assets?name=$f" | jq -r '"uploaded \(.name) (\(.size) bytes)"'
done
echo "Published 0.1.$BUILD_NUMBER. Phones update at their next check (the instant push needs GitHub Actions)."
