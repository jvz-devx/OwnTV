#!/usr/bin/env bash
# Publishes the current commit as a dev build: a pre-release on GitHub, which only dev builds update to.
#
#   tools/release/dev.sh 0.3.3 notes.md            build, check and publish
#   tools/release/dev.sh 0.3.3 notes.md --dry-run  build and check only
#
# The version is the one after the newest stable release. The script adds "-dev.<number>"; that number keeps counting,
# also across versions, so a newer dev build always has a higher version code and Android accepts it as an update.
# To move a TV from dev to stable, install a stable APK whose version code (x * 10000 + y * 100 + z) is higher.
#
# Three things keep dev builds away from stable TVs:
#   1. It is a pre-release. A stable app asks for releases/latest, and GitHub leaves pre-releases out of that.
#   2. The file ends in .apk.dev. A stable app only takes files that end in .apk.
#   3. The tag has no "v" in front, so CI does not turn it into a normal release.
#
# The signing values come from the environment, as for any release build (see app/build.gradle.kts).
set -euo pipefail
cd "$(dirname "$0")/../.."

REPO=jvz-devx/OwnTV
BASE=${1:?version, such as 0.3.3}
NOTES=${2:?file with the release notes}
DRY=${3:-}
die() { echo "dev.sh: $*" >&2; exit 1; }

[[ $BASE =~ ^([0-9]+)\.([0-9]+)\.([0-9]+)$ ]] || die "'$BASE' is not a version like 0.3.3"
CODE_BASE=$((10#${BASH_REMATCH[1]} * 10000 + 10#${BASH_REMATCH[2]} * 100 + 10#${BASH_REMATCH[3]}))
[[ -s $NOTES ]] || die "no release notes in $NOTES"
[[ -z $DRY || $DRY == --dry-run ]] || die "unknown option $DRY"
[[ -z $(git status --porcelain) ]] || die "commit your changes first"
[[ -n ${KEYSTORE_FILE:-} ]] || die "the signing values are not set"

latest() { gh api "repos/$REPO/releases/latest" --jq .tag_name; }
STABLE=$(latest)
[[ $STABLE != *dev* ]] || die "a dev build ($STABLE) is the newest normal release; fix that first"
IFS=. read -r A B C <<<"${STABLE#v}"
((CODE_BASE > A * 10000 + B * 100 + C)) || die "$BASE is not newer than the stable $STABLE"

LAST=$(git ls-remote --tags "https://github.com/$REPO.git" | sed -nE 's#.*refs/tags/[0-9.]+-dev\.([0-9]+)$#\1#p' | sort -n | tail -1)
NUMBER=$((${LAST:-0} + 1))
VERSION=$BASE-dev.$NUMBER
CODE=$((CODE_BASE + NUMBER))
echo "Dev build $VERSION (code $CODE), stable is $STABLE"

UPDATE_CHANNEL=dev VERSION_NAME=$VERSION VERSION_CODE=$CODE ./gradlew :app:assembleStandardRelease --console=plain -q
mkdir -p build/dev
APK=build/dev/owntv-jvz-$VERSION.apk
cp app/build/outputs/apk/standard/release/app-standard-release.apk "$APK"
cp "$APK" "$APK.dev"
# The lists of code Android compiles while it installs (see AppUpdater.kt). Android 12 reads another format than 9 to 11.
LIST9=${APK%.apk}.android9.dm
LIST12=${APK%.apk}.android12.dm
BUILT=app/build/outputs/apk/standard/release/baselineProfiles
cp "$BUILT/1/app-standard-release.dm" "$LIST9"
cp "$BUILT/0/app-standard-release.dm" "$LIST12"
[[ $(unzip -p "$LIST9" primary.prof | head -c 8 | xxd -p) == 70726f0030313000 ]] || die "$LIST9 is not in the format of Android 9"
[[ $(unzip -p "$LIST12" primary.prof | head -c 8 | xxd -p) == 70726f0030313500 ]] || die "$LIST12 is not in the format of Android 12"

TOOLS=$(ls -d "${ANDROID_HOME:?}"/build-tools/* | sort -V | tail -1)
BADGING=$("$TOOLS/aapt2" dump badging "$APK")
[[ $BADGING == *"name='dev.jvz.owntv' versionCode='$CODE' versionName='$VERSION'"* ]] || die "the APK is not $VERSION"
CERTS=$("$TOOLS/apksigner" verify --print-certs "$APK" 2>/dev/null)
[[ $CERTS == *cadf700fd594a16bd93859f99e87eaf5ea6dce4d73ce619c676be62525daeeee* ]] || die "the APK has another signing key"
echo "Built $APK"
[[ -z $DRY ]] || exit 0

git tag -a "$VERSION" -m "Dev build $VERSION"
git push -q "https://github.com/$REPO.git" "refs/tags/$VERSION"
gh release create "$VERSION" "$APK.dev" "$LIST9" "$LIST12" -R "$REPO" --verify-tag --prerelease --latest=false \
  --title "Dev build $VERSION" --notes-file "$NOTES"

# What a stable TV sees must be what it saw before.
AFTER=$(latest)
if [[ $AFTER != "$STABLE" ]]; then
  gh release edit "$VERSION" -R "$REPO" --draft
  die "the newest normal release became $AFTER; $VERSION is a draft again"
fi
[[ $(gh api "repos/$REPO/releases/tags/$VERSION" --jq .prerelease) == true ]] || die "$VERSION is not marked as pre-release"
echo "Published $VERSION. Stable TVs still see $AFTER."
