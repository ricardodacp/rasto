#!/usr/bin/env bash
# Builds the signed APKs for the draft release that release-please created, uploads them and
# publishes the release.
#
#   ./release.sh             # keep the notes release-please wrote from the commits
#   ./release.sh notes.md    # replace them with a Markdown file
#   RELEASE_DRY_RUN=1 ./release.sh   # build and check the APKs, publish nothing
#
# Run it after merging the release PR, from any branch. The APKs are built from the release tag
# in a temporary worktree, so commits merged into main after the release PR do not get in the
# way and do not end up in them. Needs keystore.properties and the release keystore at the
# project root, and an authenticated gh.
set -euo pipefail
cd "$(dirname "$0")"
root=$(pwd)

# SHA-256 of the release certificate, in lower case and without colons. Fill it in when the key
# is created and never change it: installs only update with the certificate they came with.
EXPECTED_CERT=ca4e1bd5eab71b96891498b97cc00ce85752e9217fb8fb4596b7c66a27a769f1

fail() { echo "release: $*" >&2; exit 1; }

notes=${1:-}
[[ -z $notes || -s $notes ]] || fail "the release notes file is empty or missing: $notes"
[[ -z $notes ]] || notes=$(realpath "$notes")
[[ -n $EXPECTED_CERT ]] || fail "EXPECTED_CERT is empty; see 'The release key' in CONTRIBUTING.md"
[[ -f keystore.properties ]] || fail "keystore.properties is missing; restore it and the keystore from the backup"
command -v gh >/dev/null || fail "the GitHub CLI (gh) is not installed"

git fetch --quiet --tags origin
# The version on main is the one the last release PR set.
version=$(git show origin/main:app/build.gradle.kts | sed -n 's/^val appVersion = "\(.*\)".*$/\1/p')
[[ -n $version ]] || fail "could not read appVersion from app/build.gradle.kts on origin/main"
tag=v$version

git rev-parse -q --verify "refs/tags/$tag" >/dev/null || fail "$tag has no tag yet; merge the release PR first"
git merge-base --is-ancestor "$tag" origin/main || fail "$tag is not on origin/main"
dry_run=${RELEASE_DRY_RUN:-0}
[[ $dry_run == 1 || $(gh release view "$tag" --json isDraft --jq .isDraft 2>/dev/null) == true ]] \
    || fail "$tag is not a draft release; it was published already or release-please did not create it"

# A worktree of the tag under build/, which Git ignores. The signing files are linked, not
# copied, so the key never leaves the project root.
work=$root/build/release-$tag
out=$(mktemp -d)
cleanup() {
    git -C "$root" worktree remove --force "$work" 2>/dev/null || rm -rf "$work"
    git -C "$root" worktree prune
    rm -rf "$out"
}
trap cleanup EXIT
rm -rf "$work"
git worktree prune
git worktree add --quiet --detach "$work" "$tag"
ln -s "$root/keystore.properties" "$work/keystore.properties"
store=$(sed -n 's/^storeFile=//p' keystore.properties)
[[ -n $store ]] || fail "keystore.properties has no storeFile"
if [[ $store != /* ]]; then
    [[ -f $store ]] || fail "the keystore $store is missing; restore it from the backup"
    mkdir -p "$(dirname "$work/$store")"
    ln -s "$root/$store" "$work/$store"
fi
[[ ! -f local.properties ]] || ln -s "$root/local.properties" "$work/local.properties"

echo "Building $version from $tag…"
(cd "$work" && ./gradlew --quiet spotlessCheck :app:testDebugUnitTest :app:lintDebug :app:assembleRelease)

sdk=${ANDROID_HOME:-$(sed -n 's/^sdk.dir=//p' local.properties 2>/dev/null)}
apksigner=$(ls -d "$sdk"/build-tools/*/apksigner 2>/dev/null | sort -V | tail -1)
[[ -x $apksigner ]] || fail "apksigner not found under $sdk/build-tools"
# rasto.apk is the one for phones; the x86_64 build is for emulators and Chromebooks.
for pair in arm64-v8a:rasto.apk x86_64:rasto-x86_64.apk; do
    apk=$work/app/build/outputs/apk/release/app-${pair%%:*}-release.apk
    [[ -f $apk ]] || fail "missing $apk"
    cert=$("$apksigner" verify --print-certs "$apk" 2>/dev/null | sed -n 's/^Signer #1 certificate SHA-256 digest: //p')
    [[ $cert == "$EXPECTED_CERT" ]] || fail "$(basename "$apk") is not signed with the release key (got ${cert:-no signature})"
    cp "$apk" "$out/${pair##*:}"
done

if [[ $dry_run == 1 ]]; then
    echo "Dry run: $tag built and checked, nothing published ($(du -h "$out/rasto.apk" | cut -f1))."
    exit 0
fi

echo "Publishing $tag…"
gh release upload "$tag" "$out"/*.apk
[[ -z $notes ]] || gh release edit "$tag" --notes-file "$notes"
gh release edit "$tag" --title "Rasto $version" --draft=false --latest
